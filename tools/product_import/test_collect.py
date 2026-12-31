import unittest
from unittest.mock import patch
from collect import blank, parse_page, fetch

C = {"sourceId":"123", "url":"https://mobile.yangkeduo.com/goods.html?goods_id=123", "category":"古币"}

class CollectorTest(unittest.TestCase):
    def test_generic_landing_is_not_a_product(self):
        result = parse_page('<meta property="og:title" content="拼多多商城"><meta property="og:image" content="https://funimg.pddpic.com/base/share_logo.jpg">', C)
        self.assertEqual(result["images"], [])
        self.assertEqual(result["collectionStatus"], "NEEDS_INPUT")

    def test_product_price_is_always_manual_and_sku_never_invented(self):
        result = parse_page('<meta property="og:title" content="铜钱"><script type="application/ld+json">{"@type":"Product","productID":"123","name":"仿古铜钱","image":"https://img.pddpic.com/a.jpg","offers":{"price":9.9}}</script>', C)
        self.assertEqual(result["name"], "仿古铜钱")
        self.assertEqual(result["skus"], [])
        self.assertFalse(result["purchaseConfirmed"])
        self.assertEqual(result["coinType"], "unverified")

    def test_unrelated_recommendation_not_imported(self):
        result = parse_page('<script type="application/ld+json">{"@type":"Product","productID":"999","name":"其他商品","image":"https://img.pddpic.com/x.jpg"}</script>', C)
        self.assertEqual(result["images"], [])

    def test_ssrf_rejected_before_request(self):
        for url in ['http://127.0.0.1/', 'https://evil.test/', 'https://pinduoduo.com.evil.test/', 'https://x:p@pinduoduo.com/']:
            with self.assertRaises(ValueError): fetch(url)
        with patch('collect.socket.getaddrinfo', return_value=[(2,1,6,'',('127.0.0.1',443))]):
            with self.assertRaises(ValueError): fetch('https://mobile.yangkeduo.com/')

if __name__ == '__main__': unittest.main()
