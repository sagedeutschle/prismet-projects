import SwiftUI

// Lightweight design tokens. Deliberately mapped to Kaleidoscope's dark-shell sensibility so that
// folding this in later is a token swap, not a restyle. Uses semantic system colors where possible
// so light/dark both look right.
enum Theme {
    static let ground = Color(nsColor: .underPageBackgroundColor)
    static let card = Color(nsColor: .controlBackgroundColor)
    static let hairline = Color.primary.opacity(0.10)

    static let textPrimary = Color.primary
    static let textSecondary = Color.secondary
    static let textMuted = Color.secondary.opacity(0.7)

    static let accent = Color(red: 0.40, green: 0.62, blue: 0.96)
    static let good = Color(red: 0.29, green: 0.72, blue: 0.45)
    static let bad = Color(red: 0.91, green: 0.40, blue: 0.37)

    static func barColor(_ tone: Tone) -> Color {
        switch tone {
        case .good: return good
        case .bad: return bad
        case .neutral: return accent
        }
    }

    static func textColor(_ tone: Tone) -> Color {
        switch tone {
        case .good: return good
        case .bad: return bad
        case .neutral: return textPrimary
        }
    }
}

struct StatBar: View {
    var fraction: Double
    var color: Color

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.hairline)
                Capsule().fill(color)
                    .frame(width: max(4, geo.size.width * min(1, max(0, fraction))))
            }
        }
        .frame(height: 6)
    }
}
