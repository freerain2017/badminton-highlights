"""Generate golden ncnn predictions for Android JNI parity tests.

Runs the exact same preprocess + inference as huji-analysis/large_model_service.py
and writes golden.json consumed by androidTest.

Output is the single canonical location read by NcnnClassifierParityTest:
app/src/main/assets/test/. The androidTest source set merges main assets, so no
manual copy/sync step is needed. Legacy files under app/src/androidTest/assets/
root are unused and can be deleted.
"""
import json
from pathlib import Path

import ncnn
import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
MODEL_DIR = ROOT / "assets/ncnn_models/badminton/singles"
PARAM = MODEL_DIR / "model.ncnn.param"
BIN = MODEL_DIR / "model.ncnn.bin"
GOLDEN_DIR = ROOT / "app/src/main/assets/test"
OUT = GOLDEN_DIR / "golden.json"
IMG_DIR = GOLDEN_DIR / "images"
IMG_DIR.mkdir(parents=True, exist_ok=True)

INPUT_SIZE = 640


def preprocess(img: Image.Image) -> np.ndarray:
    """Mirror large_model_service.py: Resize(short=640, BILINEAR) -> CenterCrop -> /255 -> CHW."""
    w, h = img.size
    if w < h:
        new_w, new_h = INPUT_SIZE, int(INPUT_SIZE * h / w)
    else:
        new_w, new_h = int(INPUT_SIZE * w / h), INPUT_SIZE
    resized = img.resize((new_w, new_h), Image.BILINEAR)
    x_off, y_off = (new_w - INPUT_SIZE) // 2, (new_h - INPUT_SIZE) // 2
    cropped = resized.crop((x_off, y_off, x_off + INPUT_SIZE, y_off + INPUT_SIZE))
    return (np.asarray(cropped, dtype=np.float32) / 255.0).transpose(2, 0, 1)


def load_net():
    net = ncnn.Net()
    net.opt.use_vulkan_compute = False
    net.opt.num_threads = 1
    net.load_param(str(PARAM))
    net.load_model(str(BIN))
    return net


def predict(net, img: Image.Image) -> list[float]:
    x = np.ascontiguousarray(preprocess(img))
    mat = ncnn.Mat(x)
    ex = net.create_extractor()
    ex.input("in0", mat)
    _, out = ex.extract("out0")
    return np.array(out).reshape(-1).astype(float).tolist()


def main():
    net = load_net()
    cases = []

    # Case 1: 1920x1080 landscape solid color with a rectangle (tests resize truncation 1137x640)
    img1 = Image.new("RGB", (1920, 1080), (40, 80, 120))
    d = ImageDraw.Draw(img1)
    d.rectangle((300, 200, 900, 700), fill=(210, 190, 60))
    p1 = IMG_DIR / "landscape_1920x1080.png"
    img1.save(p1)
    cases.append({"name": "landscape_1920x1080", "image": p1.name, "probabilities": predict(net, img1)})

    # Case 2: 1080x1920 portrait
    img2 = Image.new("RGB", (1080, 1920), (150, 60, 40))
    d = ImageDraw.Draw(img2)
    d.ellipse((200, 400, 800, 1000), fill=(30, 180, 90))
    p2 = IMG_DIR / "portrait_1080x1920.png"
    img2.save(p2)
    cases.append({"name": "portrait_1080x1920", "image": p2.name, "probabilities": predict(net, img2)})

    # Case 3: 640x640 square no resize
    img3 = Image.new("RGB", (640, 640), (200, 200, 200))
    d = ImageDraw.Draw(img3)
    d.line((0, 0, 640, 640), fill=(0, 0, 0), width=20)
    p3 = IMG_DIR / "square_640x640.png"
    img3.save(p3)
    cases.append({"name": "square_640x640", "image": p3.name, "probabilities": predict(net, img3)})

    payload = {
        "model": "badminton_singles",
        "names": {0: "pickball", 1: "playball", 2: "transition"},
        "input_size": INPUT_SIZE,
        "num_threads": 1,
        "vulkan": False,
        "cases": cases,
    }
    OUT.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    print(f"Wrote {OUT} with {len(cases)} cases")
    for c in cases:
        print(c["name"], [round(x, 6) for x in c["probabilities"]], "argmax=", int(np.argmax(c["probabilities"])))


if __name__ == "__main__":
    main()
