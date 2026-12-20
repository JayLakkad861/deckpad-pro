"""Finds what can be put on a tile: programs, files and folders, websites."""
from .apps import AppCatalog
from .files import FileBrowser, FileError
from .web import WebLookup, bookmarks

__all__ = ["AppCatalog", "FileBrowser", "FileError", "WebLookup", "bookmarks"]
