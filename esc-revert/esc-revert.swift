// esc-revert: detects 3 rapid Escape presses anywhere on macOS and sends
// Cmd+[ (the universal "back" shortcut) to recover from misclicks that
// landed on the wrong screen / loading state. Listens via CGEventTap, so
// it needs Accessibility permission.

import Cocoa
import CoreGraphics

let kEscape: CGKeyCode = 53
let kLeftBracket: CGKeyCode = 33

let WINDOW: TimeInterval = 0.5
let TRIGGER_COUNT = 3
let COOLDOWN: TimeInterval = 2.0

var escTimestamps: [Date] = []
var lastFireTime: Date = .distantPast

func log(_ msg: String) {
    let formatter = ISO8601DateFormatter()
    FileHandle.standardError.write("[\(formatter.string(from: Date()))] \(msg)\n".data(using: .utf8)!)
}

func sendBack() {
    let src = CGEventSource(stateID: .hidSystemState)
    guard let down = CGEvent(keyboardEventSource: src, virtualKey: kLeftBracket, keyDown: true),
          let up   = CGEvent(keyboardEventSource: src, virtualKey: kLeftBracket, keyDown: false) else {
        log("failed to build CGEvent")
        return
    }
    down.flags = .maskCommand
    up.flags = .maskCommand
    down.post(tap: .cghidEventTap)
    up.post(tap: .cghidEventTap)
    log("fired Cmd+[")
}

let callback: CGEventTapCallBack = { proxy, type, event, refcon in
    // Re-enable tap if macOS disabled it (can happen under heavy load / timeout)
    if type == .tapDisabledByTimeout || type == .tapDisabledByUserInput {
        if let tap = refcon?.assumingMemoryBound(to: CFMachPort.self).pointee {
            CGEvent.tapEnable(tap: tap, enable: true)
            log("tap re-enabled")
        }
        return Unmanaged.passUnretained(event)
    }

    guard type == .keyDown else { return Unmanaged.passUnretained(event) }
    let keycode = CGKeyCode(event.getIntegerValueField(.keyboardEventKeycode))
    if keycode != kEscape { return Unmanaged.passUnretained(event) }

    let now = Date()
    escTimestamps.append(now)
    escTimestamps = escTimestamps.filter { now.timeIntervalSince($0) <= WINDOW }

    if escTimestamps.count >= TRIGGER_COUNT && now.timeIntervalSince(lastFireTime) >= COOLDOWN {
        escTimestamps.removeAll()
        lastFireTime = now
        DispatchQueue.main.async { sendBack() }
    }

    return Unmanaged.passUnretained(event)
}

let eventMask: CGEventMask = (1 << CGEventType.keyDown.rawValue)
                           | (1 << CGEventType.tapDisabledByTimeout.rawValue)
                           | (1 << CGEventType.tapDisabledByUserInput.rawValue)

guard let tap = CGEvent.tapCreate(
    tap: .cghidEventTap,
    place: .headInsertEventTap,
    options: .listenOnly,
    eventsOfInterest: eventMask,
    callback: callback,
    userInfo: nil
) else {
    log("failed to create event tap — grant Accessibility to this binary and relaunch")
    exit(1)
}

let runLoopSource = CFMachPortCreateRunLoopSource(kCFAllocatorDefault, tap, 0)
CFRunLoopAddSource(CFRunLoopGetCurrent(), runLoopSource, .commonModes)
CGEvent.tapEnable(tap: tap, enable: true)
log("esc-revert running: \(TRIGGER_COUNT) Escapes within \(WINDOW)s -> Cmd+[ (cooldown \(COOLDOWN)s)")
CFRunLoopRun()
