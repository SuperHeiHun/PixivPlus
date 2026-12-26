import base64
import io
import os
import unittest
from unittest.mock import patch

import numpy as np
from fastapi.testclient import TestClient
from PIL import Image
import server


class FakeModels:
    def detect(self, image):
        mask = np.zeros(image.shape[:2], np.uint8)
        mask[22:44:5, 15:32] = 255
        return mask

    def read(self, crop):
        return 'こんにちは'

    lama = None
    repair = server.Models.repair


class ServiceTest(unittest.TestCase):
    @patch.dict(os.environ, MANGA_TOKEN='test')
    @patch.object(server, 'engine', FakeModels())
    def test_contract(self):
        path = '/v1/image/translate'
        client = TestClient(server.app)
        self.assertEqual(client.post(path).status_code, 401)
        client.headers.update({'Authorization': 'Bearer test', 'Content-Type': 'image/jpeg'})
        self.assertEqual(client.post(path, content=b'incorrect').status_code, 400)
        data = io.BytesIO()
        Image.new('RGB', (540, 320), 'white').save(data, 'JPEG')
        response = client.post(path, content=data.getvalue())
        self.assertEqual(response.status_code, 200)
        block, = response.json()['regions']
        self.assertEqual(block['text'], 'こんにちは')
        for key in ['mask', 'patch']:
            image = Image.open(io.BytesIO(base64.b64decode(block[key])))
            self.assertEqual(image.size, (block['w'], block['h']))
