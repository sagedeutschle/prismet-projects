import SwiftUI
import WebKit
import UIKit

// Native wrapper around the accessible debt-clock web app.
// The HTML/JS is bundled in Resources/web, so the app is self-contained:
// it works offline (showing a labelled estimate) and fetches live U.S. Treasury
// figures whenever there's a connection — no Mac or LAN server required.

@main
struct DebtClockApp: App {
    var body: some Scene {
        WindowGroup {
            WebView()
                .ignoresSafeArea()
                .background(Color(red: 0.027, green: 0.149, blue: 0.110)) // matches page bg
        }
    }
}

struct WebView: UIViewRepresentable {
    func makeUIView(context: Context) -> WKWebView {
        let webView = WKWebView(frame: .zero, configuration: WKWebViewConfiguration())
        webView.isOpaque = false
        webView.backgroundColor = .clear
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        if let url = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "web") {
            webView.loadFileURL(url, allowingReadAccessTo: url.deletingLastPathComponent())
        }
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}
}
