"""Optional single-worker manga service. All model paths must already exist."""
import asyncio
import base64
import hmac
import io
import os
from pathlib import Path

import cv2
import numpy as np
from fastapi import FastAPI, HTTPException, Request
from fastapi.concurrency import run_in_threadpool
from PIL import Image

app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)
lock = asyncio.Lock()
engine = None


class Models:
    def __init__(self):
        root = Path(os.environ['MANGA_MODELS']).resolve(strict=True)
        ctd = (root / 'ctd.onnx').resolve(strict=True)
        ocr = (root / 'manga-ocr').resolve(strict=True)
        os.environ['HF_HUB_OFFLINE'] = '1'
        os.environ['TRANSFORMERS_OFFLINE'] = '1'
        import onnxruntime as ort
        import torch
        from transformers import ViTImageProcessor, AutoTokenizer, VisionEncoderDecoderModel
        self.detector = ort.InferenceSession(str(ctd), providers=['CPUExecutionProvider'])
        self.processor = ViTImageProcessor.from_pretrained(ocr, local_files_only=True)
        self.tokenizer = AutoTokenizer.from_pretrained(ocr, local_files_only=True, tokenizer_type='bert-japanese')
        self.ocr = VisionEncoderDecoderModel.from_pretrained(ocr, local_files_only=True).eval()
        self.lama = None
        if (root / 'lama.pt').is_file():
            self.lama = torch.jit.load(str(root / 'lama.pt'), map_location='cpu').eval()

    def detect(self, rgb):
        h, w = rgb.shape[:2]
        scale = 1024 / max(h, w)
        x, y = round(w * scale), round(h * scale)
        frame = np.full((1024, 1024, 3), 114, np.uint8)
        frame[:y, :x] = cv2.resize(rgb, (x, y))
        tensor = frame.transpose(2, 0, 1)[None].astype(np.float32) / 255
        results = self.detector.run(None, {self.detector.get_inputs()[0].name: tensor})
        prob = next(a[0, 0] for a in results if a.ndim == 4 and a.shape[1] == 1)
        prob = cv2.resize(prob, (1024, 1024))[:y, :x]
        return (cv2.resize(prob, (w, h)) > 0.45).astype(np.uint8) * 255

    def read(self, crop):
        import torch
        image = Image.fromarray(crop).convert('L').convert('RGB')
        with torch.inference_mode():
            ids = self.ocr.generate(self.processor(image, return_tensors='pt').pixel_values, max_length=300)
        return ''.join(self.tokenizer.decode(ids[0], skip_special_tokens=True).split())

    def repair(self, rgb, mask):
        if self.lama is None:
            return cv2.inpaint(rgb, mask, 3, cv2.INPAINT_TELEA)
        import torch
        h, w = mask.shape
        scale = min(1, 768 / max(h, w))
        size = (max(1, round(w * scale)), max(1, round(h * scale)))
        def tensor(data):
            resized = cv2.resize(data, size)
            padded = cv2.copyMakeBorder(resized, 0, -size[1] % 8, 0, -size[0] % 8, cv2.BORDER_REFLECT)
            return torch.from_numpy(padded).float() / 255
        with torch.inference_mode():
            output = self.lama(tensor(rgb).permute(2, 0, 1)[None], (tensor(mask)[None, None] > 0).float())
            restored = output[0].clamp(0, 1).permute(1, 2, 0).numpy()[:size[1], :size[0]]
        return cv2.resize((restored * 255).astype(np.uint8), (w, h))


def png(array):
    if array.ndim == 3:
        array = cv2.cvtColor(array, cv2.COLOR_RGB2BGR)
    ok, data = cv2.imencode('.png', array)
    if not ok:
        raise ValueError('PNG')
    return base64.b64encode(data).decode('ascii')


def process(rgb, models):
    h, w = rgb.shape[:2]
    mask = models.detect(rgb)
    gap = max(3, max(h, w) // 90)
    joined = cv2.dilate(mask, np.ones((gap, gap), np.uint8))
    contours, _ = cv2.findContours(joined, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    boxes = [cv2.boundingRect(c) for c in contours]
    boxes = [b for b in boxes if min(b[2:]) >= 8 and b[2] * b[3] <= w * h // 3]
    boxes.sort(key=lambda b: (b[1] // (gap * 3), -b[0]))
    regions = []
    pixels = 0
    for x, y, bw, bh in boxes[:80]:
        if len(regions) == 40:
            break
        local = mask[y:y+bh, x:x+bw]
        if not 0.02 <= np.count_nonzero(local) / local.size <= 0.55:
            continue
        if pixels + local.size > w * h:
            continue
        text = models.read(rgb[y:y+bh, x:x+bw])
        if not text or len(text) > 800:
            continue
        pixels += local.size
        item = dict(x=x, y=y, w=bw, h=bh, text=text)
        margin = 48
        left, top = max(0, x-margin), max(0, y-margin)
        crop = rgb[top:y+bh+margin, left:x+bw+margin]
        bits = cv2.dilate(local, np.ones((3, 3), np.uint8))
        if np.count_nonzero(bits) <= bits.size * 0.65:
            window = np.zeros(crop.shape[:2], np.uint8)
            tile = np.s_[y-top:y-top+bh, x-left:x-left+bw]
            window[tile] = bits
            item.update(mask=png(bits), patch=png(models.repair(crop, window)[tile]))
        regions.append(item)
    return dict(width=w, height=h, regions=regions)


def handle(data):
    global engine
    try:
        with Image.open(io.BytesIO(data), formats=['JPEG']) as image:
            if min(image.size) < 8 or max(image.size) > 1920:
                raise ValueError()
            rgb = np.asarray(image.convert('RGB'))
    except Exception:
        raise HTTPException(400, 'Invalid JPEG') from None
    try:
        if engine is None:
            engine = Models()
        return process(rgb, engine)
    except Exception:
        raise HTTPException(503, 'Inference unavailable') from None


@app.post('/v1/image/translate')
async def translate(request: Request):
    token = os.environ.get('MANGA_TOKEN', '')
    if not token or not hmac.compare_digest(request.headers.get('authorization', '').encode(), ('Bearer ' + token).encode()):
        raise HTTPException(401)
    if request.headers.get('content-type') != 'image/jpeg':
        raise HTTPException(415)
    if lock.locked():
        raise HTTPException(429)
    async with lock:
        data = bytearray()
        async for chunk in request.stream():
            if len(data) + len(chunk) > 8 * 1024 * 1024:
                raise HTTPException(413)
            data.extend(chunk)
        return await run_in_threadpool(handle, data)
