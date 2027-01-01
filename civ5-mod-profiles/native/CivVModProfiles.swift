import Cocoa

private let rootPath = "\(NSHomeDirectory())/Library/Application Support/Civ V Mod Profiles"
private let switcherPath = "\(rootPath)/civ5-profile-switch.sh"
private let activeProfilePath = "\(rootPath)/active-profile.txt"
private let liveModsPath = "\(NSHomeDirectory())/Library/Application Support/Sid Meier's Civilization 5/MODS"

private extension NSColor {
    convenience init(hex: Int, alpha: CGFloat = 1.0) {
        self.init(
            calibratedRed: CGFloat((hex >> 16) & 0xff) / 255.0,
            green: CGFloat((hex >> 8) & 0xff) / 255.0,
            blue: CGFloat(hex & 0xff) / 255.0,
            alpha: alpha
        )
    }
}

private struct Profile {
    let key: String
    let title: String
    let badge: String
    let summary: String
    let launchTitle: String
    let launchCommand: String
    let accent: NSColor
    let mods: [String]
}

private class RoundedPanel: NSView {
    var fill = NSColor(hex: 0x111827, alpha: 0.82)
    var stroke = NSColor.white.withAlphaComponent(0.10)

    override init(frame frameRect: NSRect) {
        super.init(frame: frameRect)
        wantsLayer = true
    }

    required init?(coder: NSCoder) {
        super.init(coder: coder)
        wantsLayer = true
    }

    override func updateLayer() {
        layer?.backgroundColor = fill.cgColor
        layer?.borderColor = stroke.cgColor
        layer?.borderWidth = 1
        layer?.cornerRadius = 16
        layer?.cornerCurve = .continuous
    }
}

private final class ProfileCard: RoundedPanel {
    private let profile: Profile
    private let onLaunch: (Profile) -> Void

    init(profile: Profile, onLaunch: @escaping (Profile) -> Void) {
        self.profile = profile
        self.onLaunch = onLaunch
        super.init(frame: .zero)
        fill = profile.accent.withAlphaComponent(0.18)
        stroke = profile.accent.withAlphaComponent(0.72)
        build()
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    private func build() {
        translatesAutoresizingMaskIntoConstraints = false

        let title = NSTextField(labelWithString: profile.title)
        title.font = .systemFont(ofSize: 25, weight: .heavy)
        title.textColor = .white

        let badge = NSTextField(labelWithString: profile.badge.uppercased())
        badge.font = .monospacedSystemFont(ofSize: 11, weight: .semibold)
        badge.textColor = profile.accent
        badge.alignment = .center
        badge.wantsLayer = true
        badge.layer?.cornerRadius = 9
        badge.layer?.cornerCurve = .continuous
        badge.layer?.backgroundColor = profile.accent.withAlphaComponent(0.16).cgColor

        let summary = NSTextField(wrappingLabelWithString: profile.summary)
        summary.font = .systemFont(ofSize: 14, weight: .semibold)
        summary.textColor = NSColor(hex: 0xe2e8f0)

        let modList = NSTextField(wrappingLabelWithString: profile.mods.joined(separator: "  /  "))
        modList.font = .systemFont(ofSize: 12, weight: .medium)
        modList.textColor = NSColor(hex: 0xcbd5e1)

        let launchButton = makeButton(profile.launchTitle, symbol: "play.fill", action: #selector(launchProfile))
        launchButton.contentTintColor = .white
        launchButton.wantsLayer = true
        launchButton.layer?.backgroundColor = profile.accent.cgColor
        launchButton.layer?.cornerRadius = 14
        launchButton.layer?.cornerCurve = .continuous

        let header = NSStackView(views: [title, badge])
        header.orientation = .horizontal
        header.alignment = .centerY
        header.spacing = 10
        title.setContentHuggingPriority(.defaultLow, for: .horizontal)
        badge.setContentHuggingPriority(.required, for: .horizontal)

        let stack = NSStackView(views: [header, summary, modList, launchButton])
        stack.orientation = .vertical
        stack.alignment = .leading
        stack.spacing = 16
        stack.translatesAutoresizingMaskIntoConstraints = false
        addSubview(stack)

        NSLayoutConstraint.activate([
            badge.heightAnchor.constraint(equalToConstant: 24),
            badge.widthAnchor.constraint(greaterThanOrEqualToConstant: 74),
            stack.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 18),
            stack.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -18),
            stack.topAnchor.constraint(equalTo: topAnchor, constant: 18),
            stack.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -18),
            launchButton.heightAnchor.constraint(equalToConstant: 62),
            launchButton.widthAnchor.constraint(equalTo: stack.widthAnchor)
        ])
    }

    private func makeButton(_ title: String, symbol: String, action: Selector) -> NSButton {
        let button = NSButton(title: title, target: self, action: action)
        button.bezelStyle = .regularSquare
        button.isBordered = false
        button.font = .systemFont(ofSize: 22, weight: .heavy)
        button.image = NSImage(systemSymbolName: symbol, accessibilityDescription: title)
        button.imagePosition = .imageLeading
        button.contentTintColor = .white
        return button
    }

    @objc private func launchProfile() {
        onLaunch(profile)
    }
}

private final class AppDelegate: NSObject, NSApplicationDelegate {
    private var window: NSWindow!
    private let activeLabel = NSTextField(labelWithString: "stable")
    private let modsLabel = NSTextField(wrappingLabelWithString: "")
    private let logView = NSTextView()

    private let profiles = [
        Profile(
            key: "stable",
            title: "Stable Build",
            badge: "Green",
            summary: "Launch the original safe native Mac stack Codex made first.",
            launchTitle: "Launch Stable Build",
            launchCommand: "stable-launch",
            accent: NSColor(hex: 0x22c55e),
            mods: ["InfoAddict", "Faster Aircraft", "IGE", "YnAEMP"]
        ),
        Profile(
            key: "unstable",
            title: "Risky Build",
            badge: "Red",
            summary: "Launch the all-native-mods stack: bigger, prettier, less predictable.",
            launchTitle: "Launch Risky Build",
            launchCommand: "unstable-launch",
            accent: NSColor(hex: 0xef4444),
            mods: ["Stable stack", "R.E.D.", "Super Accurate Earth", "Play The World"]
        )
    ]

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.regular)
        configureMenu()
        configureDockIcon()
        buildWindow()
        refreshStatus()
        NSApp.activate(ignoringOtherApps: true)
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        true
    }

    private func configureMenu() {
        let mainMenu = NSMenu()
        let appMenuItem = NSMenuItem()
        let appMenu = NSMenu()
        appMenu.addItem(NSMenuItem(title: "Quit Civ V Mod Profiles", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q"))
        appMenuItem.submenu = appMenu
        mainMenu.addItem(appMenuItem)
        NSApp.mainMenu = mainMenu
    }

    private func configureDockIcon() {
        if let image = iconImage() {
            NSApp.applicationIconImage = image
        }
    }

    private func iconImage() -> NSImage? {
        if let path = Bundle.main.path(forResource: "launcher-icon", ofType: "png") {
            return NSImage(contentsOfFile: path)
        }
        return NSApp.applicationIconImage
    }

    private func buildWindow() {
        let frame = NSRect(x: 0, y: 0, width: 900, height: 620)
        window = NSWindow(
            contentRect: frame,
            styleMask: [.titled, .closable, .miniaturizable, .resizable, .fullSizeContentView],
            backing: .buffered,
            defer: false
        )
        window.title = "Civ V Mod Profiles"
        window.minSize = NSSize(width: 760, height: 520)
        window.titlebarAppearsTransparent = true
        window.isMovableByWindowBackground = true
        window.center()

        let root = NSVisualEffectView()
        root.material = .hudWindow
        root.blendingMode = .behindWindow
        root.state = .active
        root.wantsLayer = true
        root.layer?.backgroundColor = NSColor(hex: 0x050816).cgColor
        root.translatesAutoresizingMaskIntoConstraints = false

        let sidebar = makeSidebar()
        let main = makeMainContent()

        root.addSubview(sidebar)
        root.addSubview(main)

        NSLayoutConstraint.activate([
            sidebar.leadingAnchor.constraint(equalTo: root.leadingAnchor),
            sidebar.topAnchor.constraint(equalTo: root.topAnchor),
            sidebar.bottomAnchor.constraint(equalTo: root.bottomAnchor),
            sidebar.widthAnchor.constraint(equalToConstant: 238),
            main.leadingAnchor.constraint(equalTo: sidebar.trailingAnchor),
            main.trailingAnchor.constraint(equalTo: root.trailingAnchor),
            main.topAnchor.constraint(equalTo: root.topAnchor),
            main.bottomAnchor.constraint(equalTo: root.bottomAnchor)
        ])

        window.contentView = root
        window.makeKeyAndOrderFront(nil)
    }

    private func makeSidebar() -> NSView {
        let sidebar = NSView()
        sidebar.translatesAutoresizingMaskIntoConstraints = false
        sidebar.wantsLayer = true
        sidebar.layer?.backgroundColor = NSColor(hex: 0x070a14, alpha: 0.88).cgColor

        let icon = NSImageView(image: iconImage() ?? NSImage())
        icon.imageScaling = .scaleProportionallyUpOrDown
        icon.wantsLayer = true
        icon.layer?.cornerRadius = 24
        icon.layer?.cornerCurve = .continuous
        icon.layer?.masksToBounds = true
        icon.layer?.borderColor = NSColor.white.withAlphaComponent(0.18).cgColor
        icon.layer?.borderWidth = 1

        let title = NSTextField(labelWithString: "Civ V")
        title.font = .systemFont(ofSize: 30, weight: .heavy)
        title.textColor = .white
        title.alignment = .center

        let subtitle = NSTextField(labelWithString: "Mod Profiles")
        subtitle.font = .systemFont(ofSize: 13, weight: .semibold)
        subtitle.textColor = NSColor(hex: 0x94a3b8)
        subtitle.alignment = .center

        let activeTitle = NSTextField(labelWithString: "ACTIVE STACK")
        activeTitle.font = .monospacedSystemFont(ofSize: 10, weight: .bold)
        activeTitle.textColor = NSColor(hex: 0x64748b)
        activeTitle.alignment = .center

        activeLabel.font = .systemFont(ofSize: 18, weight: .bold)
        activeLabel.textColor = NSColor(hex: 0x22c55e)
        activeLabel.alignment = .center

        let statusPanel = RoundedPanel()
        statusPanel.fill = NSColor(hex: 0x0f172a, alpha: 0.72)
        statusPanel.translatesAutoresizingMaskIntoConstraints = false
        statusPanel.addSubview(activeTitle)
        statusPanel.addSubview(activeLabel)
        activeTitle.translatesAutoresizingMaskIntoConstraints = false
        activeLabel.translatesAutoresizingMaskIntoConstraints = false

        let stack = NSStackView(views: [icon, title, subtitle, statusPanel])
        stack.orientation = .vertical
        stack.alignment = .centerX
        stack.spacing = 14
        stack.translatesAutoresizingMaskIntoConstraints = false
        sidebar.addSubview(stack)

        NSLayoutConstraint.activate([
            icon.widthAnchor.constraint(equalToConstant: 118),
            icon.heightAnchor.constraint(equalToConstant: 118),
            statusPanel.widthAnchor.constraint(equalToConstant: 176),
            statusPanel.heightAnchor.constraint(equalToConstant: 78),
            activeTitle.topAnchor.constraint(equalTo: statusPanel.topAnchor, constant: 16),
            activeTitle.leadingAnchor.constraint(equalTo: statusPanel.leadingAnchor, constant: 12),
            activeTitle.trailingAnchor.constraint(equalTo: statusPanel.trailingAnchor, constant: -12),
            activeLabel.topAnchor.constraint(equalTo: activeTitle.bottomAnchor, constant: 8),
            activeLabel.leadingAnchor.constraint(equalTo: statusPanel.leadingAnchor, constant: 12),
            activeLabel.trailingAnchor.constraint(equalTo: statusPanel.trailingAnchor, constant: -12),
            stack.topAnchor.constraint(equalTo: sidebar.topAnchor, constant: 44),
            stack.leadingAnchor.constraint(equalTo: sidebar.leadingAnchor, constant: 24),
            stack.trailingAnchor.constraint(equalTo: sidebar.trailingAnchor, constant: -24)
        ])

        return sidebar
    }

    private func makeMainContent() -> NSView {
        let main = NSView()
        main.translatesAutoresizingMaskIntoConstraints = false

        let heading = NSTextField(labelWithString: "Choose Your Build")
        heading.font = .systemFont(ofSize: 34, weight: .heavy)
        heading.textColor = .white

        let subheading = NSTextField(labelWithString: "Two buttons. Green is the original stable stack. Red is the risky all-native-mods stack.")
        subheading.font = .systemFont(ofSize: 14, weight: .medium)
        subheading.textColor = NSColor(hex: 0x94a3b8)

        let refreshButton = NSButton(title: "Refresh", target: self, action: #selector(refreshButtonPressed))
        refreshButton.bezelStyle = .rounded
        refreshButton.image = NSImage(systemSymbolName: "arrow.clockwise", accessibilityDescription: "Refresh")
        refreshButton.imagePosition = .imageLeading

        let headerText = NSStackView(views: [heading, subheading])
        headerText.orientation = .vertical
        headerText.alignment = .leading
        headerText.spacing = 4

        let header = NSStackView(views: [headerText, refreshButton])
        header.orientation = .horizontal
        header.alignment = .top
        header.spacing = 16
        headerText.setContentHuggingPriority(.defaultLow, for: .horizontal)
        refreshButton.setContentHuggingPriority(.required, for: .horizontal)

        let cards = profiles.map { profile in
            ProfileCard(profile: profile) { [weak self] profile in
                self?.launchProfile(profile)
            }
        }
        let cardStack = NSStackView(views: cards)
        cardStack.orientation = .vertical
        cardStack.spacing = 14
        cardStack.distribution = .fillEqually

        let modsPanel = RoundedPanel()
        modsPanel.fill = NSColor(hex: 0x0f172a, alpha: 0.68)
        modsPanel.translatesAutoresizingMaskIntoConstraints = false

        let liveTitle = NSTextField(labelWithString: "LIVE MODS")
        liveTitle.font = .monospacedSystemFont(ofSize: 10, weight: .bold)
        liveTitle.textColor = NSColor(hex: 0x64748b)

        modsLabel.font = .systemFont(ofSize: 12, weight: .medium)
        modsLabel.textColor = NSColor(hex: 0xcbd5e1)

        logView.isEditable = false
        logView.drawsBackground = false
        logView.textColor = NSColor(hex: 0xe2e8f0)
        logView.font = .monospacedSystemFont(ofSize: 11, weight: .regular)
        logView.string = "Ready."

        let scroll = NSScrollView()
        scroll.documentView = logView
        scroll.hasVerticalScroller = true
        scroll.drawsBackground = false

        let bottomStack = NSStackView(views: [liveTitle, modsLabel, scroll])
        bottomStack.orientation = .vertical
        bottomStack.alignment = .leading
        bottomStack.spacing = 8
        bottomStack.translatesAutoresizingMaskIntoConstraints = false
        modsPanel.addSubview(bottomStack)

        let stack = NSStackView(views: [header, cardStack, modsPanel])
        stack.orientation = .vertical
        stack.alignment = .leading
        stack.spacing = 18
        stack.translatesAutoresizingMaskIntoConstraints = false
        main.addSubview(stack)

        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: main.leadingAnchor, constant: 32),
            stack.trailingAnchor.constraint(equalTo: main.trailingAnchor, constant: -32),
            stack.topAnchor.constraint(equalTo: main.topAnchor, constant: 42),
            stack.bottomAnchor.constraint(equalTo: main.bottomAnchor, constant: -26),
            header.widthAnchor.constraint(equalTo: stack.widthAnchor),
            cardStack.widthAnchor.constraint(equalTo: stack.widthAnchor),
            modsPanel.widthAnchor.constraint(equalTo: stack.widthAnchor),
            modsPanel.heightAnchor.constraint(equalToConstant: 136),
            bottomStack.leadingAnchor.constraint(equalTo: modsPanel.leadingAnchor, constant: 16),
            bottomStack.trailingAnchor.constraint(equalTo: modsPanel.trailingAnchor, constant: -16),
            bottomStack.topAnchor.constraint(equalTo: modsPanel.topAnchor, constant: 14),
            bottomStack.bottomAnchor.constraint(equalTo: modsPanel.bottomAnchor, constant: -14),
            scroll.widthAnchor.constraint(equalTo: bottomStack.widthAnchor),
            scroll.heightAnchor.constraint(greaterThanOrEqualToConstant: 58)
        ])

        return main
    }

    @objc private func refreshButtonPressed() {
        refreshStatus()
        appendLog("Refreshed live profile state.")
    }

    private func launchProfile(_ profile: Profile) {
        runSwitcher(command: profile.launchCommand)
    }

    private func runSwitcher(command: String) {
        appendLog("$ \(switcherPath) \(command)")
        setControlsEnabled(false)

        DispatchQueue.global(qos: .userInitiated).async {
            let process = Process()
            process.executableURL = URL(fileURLWithPath: switcherPath)
            process.arguments = [command]
            var environment = ProcessInfo.processInfo.environment
            environment["CIV5_PROFILE_ROOT"] = rootPath
            environment["CIV5_CACHE_BACKUP_ROOT"] = "\(rootPath)/backups/cache"
            process.environment = environment

            let pipe = Pipe()
            process.standardOutput = pipe
            process.standardError = pipe

            do {
                try process.run()
                process.waitUntilExit()
                let data = pipe.fileHandleForReading.readDataToEndOfFile()
                let output = String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                DispatchQueue.main.async {
                    self.appendLog(output.isEmpty ? "Done." : output)
                    self.refreshStatus()
                    self.setControlsEnabled(true)
                }
            } catch {
                DispatchQueue.main.async {
                    self.appendLog("Failed: \(error.localizedDescription)")
                    self.setControlsEnabled(true)
                }
            }
        }
    }

    private func setControlsEnabled(_ enabled: Bool) {
        window.contentView?.subviewsRecursive().compactMap { $0 as? NSControl }.forEach { $0.isEnabled = enabled }
    }

    private func refreshStatus() {
        let rawActive = (try? String(contentsOfFile: activeProfilePath, encoding: .utf8))?
            .trimmingCharacters(in: CharacterSet.whitespacesAndNewlines) ?? ""
        let active = rawActive.isEmpty ? "unknown" : rawActive
        activeLabel.stringValue = active == "unstable" ? "risky" : active
        activeLabel.textColor = active == "unstable" ? NSColor(hex: 0xef4444) : (active == "vanilla" ? NSColor(hex: 0x38bdf8) : NSColor(hex: 0x22c55e))

        let mods = liveMods()
        modsLabel.stringValue = mods.isEmpty ? "none" : mods.joined(separator: "  /  ")
    }

    private func liveMods() -> [String] {
        guard let contents = try? FileManager.default.contentsOfDirectory(atPath: liveModsPath) else {
            return []
        }
        return contents
            .filter { item in
                var isDirectory: ObjCBool = false
                let path = "\(liveModsPath)/\(item)"
                return FileManager.default.fileExists(atPath: path, isDirectory: &isDirectory) && isDirectory.boolValue
            }
            .sorted()
    }

    private func appendLog(_ text: String) {
        let next = logView.string == "Ready." ? text : "\(logView.string)\n\n\(text)"
        logView.string = next
        logView.scrollToEndOfDocument(nil)
    }
}

private extension NSView {
    func subviewsRecursive() -> [NSView] {
        subviews + subviews.flatMap { $0.subviewsRecursive() }
    }
}

@main
private struct CivVModProfilesApp {
    static func main() {
        let app = NSApplication.shared
        let delegate = AppDelegate()
        app.delegate = delegate
        app.run()
    }
}
