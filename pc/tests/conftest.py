import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))


@pytest.fixture(autouse=True)
def no_real_apps(monkeypatch):
    """Tests of the whole app must not search the PC they run on."""
    from deckpad.platform.dryrun import DryRunPlatform
    monkeypatch.setattr(DryRunPlatform, "scan_apps", lambda self, folders: [])
