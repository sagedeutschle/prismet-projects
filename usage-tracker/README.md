# Usage Tracker

Run `python3 usage_tracker.py --print` for a JSON summary or `python3 usage_tracker.py` for the local dashboard. An optional pywebview installation provides a native window.

This utility reads Claude Code and Codex usage records from your home directory. It estimates API-equivalent costs using the rates in the script. Customize `CLAUDE_ACCOUNTS` to add more local profiles. The published copy uses default paths and contains no usage records.
