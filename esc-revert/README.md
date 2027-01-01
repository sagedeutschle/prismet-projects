# Escape Revert

Press Escape three times within half a second to send the standard macOS Back shortcut, Command–[. The utility waits two seconds before firing again.

```sh
swiftc -O -framework Cocoa esc-revert.swift -o esc-revert
./esc-revert
```

The program listens for keyboard events and reacts to Escape. macOS requires Accessibility permission for the event tap. Stop it with Control-C in the terminal.
