#!/usr/bin/env python3
"""Public PDD metadata -> resumable drafts. No login bypass; never infer prices/SKUs."""
import argparse
import hashlib
import html
import http.client
import io
import ipaddress
import json
import os
import re
import socket
import ssl
import certifi
import time
from datetime import datetime, timezone
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urlparse, parse_qs, urljoin

PAGE_HOSTS = ("yangkeduo.com", "pinduoduo.com")
IMAGE_HOSTS = ("pddpic.com", "pinduoduo.com", "yangkeduo.com")


def allowed(host, domains):
    return any(host == d or host.endswith("." + d) for d in domains)


def fetch(url, domains=PAGE_HOSTS, limit=5_000_000):
    """Pin the checked public IP; preserve TLS hostname; validate every redirect."""
    for _ in range(6):
        p = urlparse(url)
        if p.scheme != "https" or p.username or p.password or p.port not in (None, 443) or not allowed(p.hostname or "", domains):
            raise ValueError("UNSUPPORTED_URL")
        addresses = [a[4][0] for a in socket.getaddrinfo(p.hostname, 443, type=socket.SOCK_STREAM)]
        if not addresses or any(not ipaddress.ip_address(a).is_global for a in addresses):
            raise ValueError("UNSAFE_ADDRESS")
        conn = http.client.HTTPSConnection(p.hostname, timeout=20)
        raw = socket.create_connection((addresses[0], 443), timeout=20)
        conn.sock = ssl.create_default_context(cafile=certifi.where()).wrap_socket(raw, server_hostname=p.hostname)
        try:
            conn.request("GET", (p.path or "/") + ("?" + p.query if p.query else ""), headers={"User-Agent": "Mozilla/5.0", "Accept-Encoding": "identity"})
            response = conn.getresponse()
            if response.status in (301, 302, 303, 307, 308):
                url = urljoin(url, response.getheader("Location", "")); continue
            if response.status != 200:
                raise ValueError("HTTP_" + str(response.status))
            if int(response.getheader("Content-Length", "0")) > limit:
                raise ValueError("RESPONSE_TOO_LARGE")
            body = response.read(limit + 1)
            if len(body) > limit:
                raise ValueError("RESPONSE_TOO_LARGE")
            return body, url
        finally:
            conn.close()
    raise ValueError("TOO_MANY_REDIRECTS")


class Metadata(HTMLParser):
    def __init__(self):
        super().__init__(); self.meta = {}; self.scripts = []; self.script = None

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == "meta":
            self.meta[a.get("property", a.get("name", ""))] = a.get("content", "")
        if tag == "script" and a.get("type") == "application/ld+json":
            self.script = ""

    def handle_data(self, data):
        if self.script is not None: self.script += data

    def handle_endtag(self, tag):
        if tag == "script" and self.script is not None:
            self.scripts.append(self.script); self.script = None


def blank(candidate):
    return {
        "sourceId": candidate["sourceId"], "sourceUrl": candidate["url"],
        "name": "", "candidateName": candidate.get("name", ""),
        "category": candidate.get("category", ""), "description": "",
        "images": [], "detailImages": [], "skus": [], "skuComplete": False,
        "purchaseConfirmed": False, "shippingConfirmed": False, "rightsEvidence": "",
        "coinType": "unverified" if candidate.get("category") == "古币" else "",
        "collectionStatus": "NEEDS_INPUT", "missing": ["price", "skus", "images", "description"],
    }


def parse_page(document, candidate):
    result = blank(candidate)
    parser = Metadata(); parser.feed(document)
    # Generic download/recommendation landing pages are not the requested product.
    generic = (parser.meta.get("og:title", "").strip() in ("", "拼多多", "拼多多商城") or any(x in parser.meta.get("og:title", "") for x in ["APP下载", "拼多多官网", "登录"]))
    meta_id = parse_qs(urlparse(parser.meta.get("og:url", "")).query).get("goods_id", [""])[0]
    if not generic and meta_id == candidate["sourceId"]:
        result["name"] = html.unescape(parser.meta.get("og:title", ""))
        result["description"] = html.unescape(parser.meta.get("og:description", parser.meta.get("description", "")))
        if parser.meta.get("og:image"): result["images"] = [parser.meta["og:image"]]
    for script in parser.scripts:
        try: root = json.loads(script)
        except (ValueError, TypeError): continue
        nodes = root if isinstance(root, list) else root.get("@graph", [root]) if isinstance(root, dict) else []
        for node in nodes:
            if not isinstance(node, dict) or node.get("@type") != "Product": continue
            product_id = str(node.get("productID", ""))
            node_id = parse_qs(urlparse(str(node.get("url", ""))).query).get("goods_id", [""])[0]
            if candidate["sourceId"] not in (product_id, node_id): continue
            result["name"] = str(node.get("name", result["name"]))
            result["description"] = str(node.get("description", result["description"]))
            imgs = node.get("image", [])
            result["images"] = [imgs] if isinstance(imgs, str) else [i for i in imgs if isinstance(i, str)] if isinstance(imgs, list) else []
    # Never use unrelated page images, recommendation prices, or inferred variants.
    result["missing"] = [k for k in ("name", "description", "images", "skus") if not result[k]] + ["price"]
    result["collectionStatus"] = "PARTIAL" if result["name"] else "NEEDS_INPUT"
    if not result["name"]:
        result["error"] = "PUBLIC_PAGE_HAS_NO_PRODUCT_DATA"
    result["fetchedAt"] = datetime.now(timezone.utc).isoformat()
    return result


def upload_images(product):
    import boto3
    from botocore.config import Config
    from PIL import Image
    Image.MAX_IMAGE_PIXELS = 40_000_000
    key = os.environ.get("PRODUCT_STORAGE_ACCESS_KEY_ID")
    secret = os.environ.get("PRODUCT_STORAGE_SECRET_ACCESS_KEY")
    if not key or not secret: raise ValueError("OSS_CREDENTIALS_MISSING")
    client = boto3.client("s3", endpoint_url=os.environ.get("PRODUCT_STORAGE_ENDPOINT", "https://s3.cn-north-1.jdcloud-oss.com"),
        aws_access_key_id=key, aws_secret_access_key=secret, region_name=os.environ.get("PRODUCT_STORAGE_REGION", "cn-north-1"),
        config=Config(signature_version="s3v4", s3={"addressing_style": "virtual"}, request_checksum_calculation="when_required", response_checksum_validation="when_required"))
    base = os.environ.get("PRODUCT_STORAGE_PUBLIC_BASE_URL", "https://mini-program-nephew.s3.cn-north-1.jdcloud-oss.com").rstrip("/")
    bucket = os.environ.get("PRODUCT_STORAGE_BUCKET", "mini-program-nephew")
    def upload(url):
        if url.startswith(base + "/mall/products/"): return url
        data, _ = fetch(url, IMAGE_HOSTS, 10 * 1024 * 1024)
        with Image.open(io.BytesIO(data)) as image:
            if image.format not in ("JPEG", "PNG", "WEBP") or image.width * image.height > 40_000_000:
                raise ValueError("INVALID_IMAGE")
            image.load(); output = io.BytesIO()
            # Re-encode to discard untrusted metadata and polyglot content.
            image.convert("RGB").save(output, format="JPEG", quality=90)
        clean = output.getvalue(); name = "mall/products/" + hashlib.sha256(clean).hexdigest() + ".jpg"
        client.put_object(Bucket=bucket, Key=name, Body=clean, ContentType="image/jpeg")
        return base + "/" + name
    for field in ("images", "detailImages"):
        product[field] = [upload(u) for u in product.get(field, [])]
    for sku in product.get("skus", []):
        if sku.get("image"): sku["image"] = upload(sku["image"])
    return product


def push(product, base):
    import requests
    token = os.environ.get("PRODUCT_ADMIN_TOKEN", "")
    if len(token) < 32: raise ValueError("ADMIN_TOKEN_MISSING")
    p = urlparse(base)
    if p.scheme != "https" and not (p.scheme == "http" and p.hostname in ("localhost", "127.0.0.1")):
        raise ValueError("管理接口需要 HTTPS（本机除外）")
    r = requests.post(base.rstrip("/") + "/admin/products/drafts", json={"content": product}, headers={"X-Product-Admin-Token": token}, timeout=30, allow_redirects=False)
    r.raise_for_status(); body = r.json()
    if body.get("code") != 200: raise ValueError(body.get("message", "IMPORT_FAILED"))
    return body["data"]["id"]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--candidates", type=Path)
    ap.add_argument("--out", type=Path, default=Path("data/product-drafts"))
    ap.add_argument("--retry", action="store_true", help="retry failed collection; never overwrite edited drafts")
    ap.add_argument("--upload", action="store_true")
    ap.add_argument("--push", metavar="API_BASE")
    ap.add_argument("--file", type=Path, help="upload/push an operator-completed draft without collecting")
    args = ap.parse_args(); args.out.mkdir(parents=True, exist_ok=True)
    if args.file:
        product = json.loads(args.file.read_text());
        if args.upload: upload_images(product)
        args.file.write_text(json.dumps(product, ensure_ascii=False, indent=2))
        if args.push: print("draftId:", push(product, args.push))
        return
    if not args.candidates: ap.error("provide --candidates or --file")
    candidates = json.loads(args.candidates.read_text())
    for candidate in candidates:
        source_id = str(candidate["sourceId"])
        if not re.fullmatch(r"\d{1,30}", source_id): raise ValueError("INVALID_SOURCE_ID")
        candidate["sourceId"] = source_id; path = args.out / (source_id + ".json")
        if path.exists() and not args.retry:
            print(source_id, "SKIPPED_EXISTING"); continue
        result = blank(candidate)
        try:
            data, final_url = fetch(candidate["url"])
            result = parse_page(data.decode("utf-8", errors="replace"), candidate)
            result["resolvedUrl"] = final_url
            if args.upload: upload_images(result)
            if args.push: result["draftId"] = push(result, args.push)
        except Exception as e:
            # No credentials, cookies, request headers or exception payloads in output.
            result["collectionStatus"] = "NEEDS_INPUT"
            result["error"] = str(e) if isinstance(e, ValueError) else type(e).__name__
        # Retried responses are separate: never replace a manually edited draft.
        if path.exists(): path = args.out / (source_id + ".retry.json")
        temporary = path.with_suffix(".tmp")
        temporary.write_text(json.dumps(result, ensure_ascii=False, indent=2)); temporary.replace(path)
        print(source_id, result["collectionStatus"], result.get("error", "")); time.sleep(1)


if __name__ == "__main__": main()
