#!/usr/bin/env python3
"""Send candidate drafts to the protected backend; never publish or set prices."""
import json
import os
from pathlib import Path
from collect import push

def main():
    base = os.environ.get("PRODUCT_API_BASE", "")
    if not base:
        raise SystemExit("请设置 PRODUCT_API_BASE，例如 https://你的域名/api")
    rows = json.loads(Path(__file__).with_name("candidate-drafts.json").read_text())
    for item in rows:
        print(item["sourceId"], "draftId", push(item, base))

if __name__ == "__main__": main()
