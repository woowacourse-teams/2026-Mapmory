"""Compatibility entry point for development deployment notifications."""
import runpy
from pathlib import Path

if __name__ == "__main__":
    runpy.run_path(str(Path(__file__).with_name("notify-deployment.py")), run_name="__main__")
