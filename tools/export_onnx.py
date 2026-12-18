"""Export a trained detector (from larvae-screening/src/detector.py) to ONNX for the Android app.
The architecture (TinyUNet, or MNV3UNet from roadmap 1b) is read from the run's config.json.

The exported graph does the whole post-processing too, so the app only has to
threshold one output:
  input  "image": float32 [1, 3, H, W], RGB in 0..1, H and W multiples of 8
                  (the app resizes the photo so the long side is 1024, then pads)
  output "peaks": float32 [1, 1, H, W], the heat-map probability where it is a
                  local maximum in a 7x7 window, else 0. A larva/egg = peaks > threshold.

Usage:
  python export_onnx.py <run_dir> <out.onnx>
"""
import sys
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "larvae-screening" / "src"))
import detector as D  # noqa: E402


class WithPeaks(nn.Module):
    def __init__(self, net):
        super().__init__()
        self.net = net

    def forward(self, x):
        p = torch.sigmoid(self.net(x))
        m = F.max_pool2d(p, 7, 1, 3)
        return p * (p >= m).float()


def main(run_dir, out):
    net = D.make_model(D.run_arch(run_dir), pretrained=False)  # arch from the run's config.json (default TinyUNet)
    net.load_state_dict(torch.load(Path(run_dir) / "model.pt", map_location="cpu", weights_only=True))
    net.eval()
    model = WithPeaks(net).eval()
    x = torch.rand(1, 3, 768, 1024)
    torch.onnx.export(model, x, out, input_names=["image"], output_names=["peaks"], opset_version=17,
                      dynamic_axes={"image": {2: "H", 3: "W"}, "peaks": {2: "H", 3: "W"}}, dynamo=False)
    # check ONNX Runtime gives the same answer as PyTorch on a different size
    import onnxruntime as ort
    x = torch.rand(1, 3, 1024, 776)
    with torch.no_grad():
        ref = model(x).numpy()
    got = ort.InferenceSession(out, providers=["CPUExecutionProvider"]).run(None, {"image": x.numpy()})[0]
    print(out, f"{Path(out).stat().st_size / 1e6:.2f} MB", "max diff", float(np.abs(ref - got).max()))


if __name__ == "__main__":
    main(*sys.argv[1:])
