"""Plugin loading. Plugin authors import deckpad.plugin instead."""
from .manager import PluginManager, PluginSource

__all__ = ["PluginManager", "PluginSource"]
