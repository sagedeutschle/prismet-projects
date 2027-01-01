import SwiftUI

struct ExplorerView: View {
    @ObservedObject var model: ExplorerModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                searchBar
                if model.showingSettings { keyCard }

                if let snap = model.snapshot, !model.isPrivate {
                    if model.isDemo { demoBanner }
                    profileHeader(snap)
                    kpiRow(snap)
                    valueNote
                    lensChips
                    blurbBlock(snap)
                    resultBlock(snap)
                    footer(snap)
                } else if let snap = model.snapshot, model.isPrivate {
                    profileHeader(snap)
                    privateState
                } else if model.isLoading {
                    loadingState
                } else if let err = model.errorText {
                    errorState(err)
                } else if !model.showingSettings {
                    emptyPrompt
                }
            }
            .padding(20)
            .frame(maxWidth: 860, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(Theme.ground)
    }

    // MARK: search

    private var searchBar: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").foregroundStyle(Theme.textMuted)
            TextField("Steam ID, vanity name, or profile URL", text: $model.query)
                .textFieldStyle(.plain)
                .onSubmit { Task { await model.load() } }
            if model.isLoading { ProgressView().controlSize(.small) }
            Button("Unwrap") { Task { await model.load() } }
                .buttonStyle(.borderedProminent)
            Button {
                model.showingSettings.toggle()
            } label: {
                Image(systemName: "key")
                    .foregroundStyle(model.hasKey ? Theme.good : Theme.textMuted)
            }
            .buttonStyle(.plain)
            .help(model.hasKey ? "Steam API key connected" : "Add your Steam API key")
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.hairline))
    }

    // MARK: key entry

    private var keyCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(model.hasKey ? "Steam API key" : "Connect Steam").font(.system(size: 16, weight: .medium))
                Spacer()
                Button { model.showingSettings = false } label: { Image(systemName: "xmark").foregroundStyle(Theme.textMuted) }
                    .buttonStyle(.plain)
            }
            Text("Real profiles need a free Steam Web API key. It's stored only on this Mac — never in the app or the cloud.")
                .font(.system(size: 13)).foregroundStyle(Theme.textSecondary).fixedSize(horizontal: false, vertical: true)
            Link(destination: URL(string: "https://steamcommunity.com/dev/apikey")!) {
                HStack(spacing: 5) { Text("Get a free key"); Image(systemName: "arrow.up.right") }.font(.system(size: 13))
            }
            HStack(spacing: 8) {
                TextField("Paste your key here", text: $model.keyDraft)
                    .textFieldStyle(.roundedBorder)
                    .font(.system(size: 13, design: .monospaced))
                    .onSubmit { model.saveKey() }
                Button("Save") { model.saveKey() }.buttonStyle(.borderedProminent)
            }
            if model.hasKey {
                Text("Key connected — type any public profile above and hit Unwrap.")
                    .font(.system(size: 12)).foregroundStyle(Theme.good)
            }
        }
        .padding(16)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.hairline))
    }

    private var demoBanner: some View {
        HStack(spacing: 10) {
            Image(systemName: "sparkles").foregroundStyle(Theme.accent)
            Text(model.hasKey
                 ? "Demo library — type any Steam ID, vanity name, or profile URL above and Unwrap it."
                 : "This is the demo library. Add your Steam key to unwrap real profiles.")
                .font(.system(size: 13)).foregroundStyle(Theme.textSecondary)
            Spacer()
            if !model.hasKey {
                Button("Add key") { model.showingSettings = true }.buttonStyle(.bordered).controlSize(.small)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 10)
        .background(Theme.accent.opacity(0.10), in: RoundedRectangle(cornerRadius: 10))
    }

    // MARK: profile

    private func profileHeader(_ s: SteamProfileSnapshot) -> some View {
        HStack(spacing: 14) {
            RoundedRectangle(cornerRadius: 14)
                .fill(Theme.accent.opacity(0.18))
                .frame(width: 52, height: 52)
                .overlay(Text(s.player.avatarInitials).font(.system(size: 20, weight: .medium)).foregroundStyle(Theme.accent))
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 8) {
                    Text(s.player.personaName).font(.system(size: 20, weight: .medium))
                    if let level = s.steamLevel {
                        Text("level \(level)")
                            .font(.system(size: 12, weight: .medium)).foregroundStyle(Theme.accent)
                            .padding(.horizontal, 9).padding(.vertical, 2)
                            .background(Theme.accent.opacity(0.16), in: Capsule())
                    }
                }
                Text(subtitle(s)).font(.system(size: 13)).foregroundStyle(Theme.textMuted)
            }
            Spacer()
        }
    }

    private func subtitle(_ s: SteamProfileSnapshot) -> String {
        var parts: [String] = []
        if let year = s.player.memberSinceYear { parts.append("on Steam since \(year)") }
        parts.append(s.visibility == .publicProfile ? "public profile" : (s.visibility == .privateProfile ? "private profile" : "partial data"))
        if !s.ownedGames.isEmpty { parts.append("\(s.ownedGames.count) games") }
        return parts.joined(separator: " · ")
    }

    // MARK: KPI tiles

    private func kpiRow(_ s: SteamProfileSnapshot) -> some View {
        let rare = SteamMetrics.rarestUnlockPercent(s)
        return LazyVGrid(columns: [GridItem(.adaptive(minimum: 132), spacing: 10)], spacing: 10) {
            kpiTile("lifetime hours", Fmt.integer(SteamMetrics.totalHours(s)), Theme.textPrimary)
            kpiTile("full-price value", Fmt.money(SteamMetrics.estLibraryValue(s)), Theme.textPrimary)
            kpiTile("pile of shame", Fmt.money(SteamMetrics.pileOfShameValue(s)), Theme.bad)
            kpiTile("rarest unlock", rare.map { Fmt.percent($0) } ?? "—", Theme.accent)
        }
    }

    private func kpiTile(_ label: String, _ value: String, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.system(size: 12)).foregroundStyle(Theme.textMuted)
            Text(value).font(.system(size: 22, weight: .medium)).foregroundStyle(color).monospacedDigit()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 10))
    }

    private var valueNote: some View {
        HStack(alignment: .top, spacing: 6) {
            Image(systemName: "tag").font(.system(size: 11))
            Text("Full-price value is today's store price. Steam never reveals what you actually paid, so real sale-savings can't be shown here.")
                .fixedSize(horizontal: false, vertical: true)
        }
        .font(.system(size: 11.5)).foregroundStyle(Theme.textMuted)
    }

    // MARK: lens chips

    private var lensChips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(LensCatalog.all) { lens in lensChip(lens) }
            }
            .padding(.vertical, 2)
        }
    }

    private func lensChip(_ lens: Lens) -> some View {
        let selected = lens.id == model.selectedLensID
        return Button {
            withAnimation(.easeOut(duration: 0.16)) { model.selectedLensID = lens.id }
        } label: {
            HStack(spacing: 6) { Image(systemName: lens.symbol); Text(lens.title) }
                .font(.system(size: 13, weight: selected ? .medium : .regular))
                .padding(.horizontal, 12).padding(.vertical, 7)
                .background(selected ? Theme.textPrimary : Theme.card, in: Capsule())
                .foregroundStyle(selected ? Theme.ground : Theme.textSecondary)
                .overlay(Capsule().stroke(Theme.hairline, lineWidth: selected ? 0 : 1))
        }
        .buttonStyle(.plain)
    }

    // MARK: blurb + results

    private func blurbBlock(_ s: SteamProfileSnapshot) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(model.selectedLens.blurb(s))
                .font(.system(size: 14)).foregroundStyle(Theme.textPrimary).fixedSize(horizontal: false, vertical: true)
            if let note = model.selectedLens.note {
                Text(note).font(.system(size: 12)).foregroundStyle(Theme.textMuted).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    @ViewBuilder
    private func resultBlock(_ s: SteamProfileSnapshot) -> some View {
        switch LensCatalog.evaluate(model.selectedLens, s) {
        case .list(let rows):
            if rows.isEmpty {
                Text("Nothing here yet — which is its own kind of achievement.")
                    .font(.system(size: 13)).foregroundStyle(Theme.textMuted)
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 8)
            } else {
                VStack(spacing: 8) { ForEach(rows) { LensRowView(row: $0) } }
            }
        case .bars(let bars):
            VStack(spacing: 8) { ForEach(bars) { BarRowView(bar: $0) } }
        }
    }

    private func footer(_ s: SteamProfileSnapshot) -> some View {
        let enriched = s.ownedGames.filter { $0.genre != nil || $0.priceEstimateCents != nil }.count
        return HStack(alignment: .top, spacing: 6) {
            Image(systemName: "info.circle").font(.system(size: 11))
            Text(footerText(total: s.ownedGames.count, enriched: enriched))
                .fixedSize(horizontal: false, vertical: true)
        }
        .font(.system(size: 11.5)).foregroundStyle(Theme.textMuted).padding(.top, 6)
    }

    private func footerText(total: Int, enriched: Int) -> String {
        if model.isDemo {
            return "Demo data · value figures are estimates from current store price · hours are lifetime, not monthly."
        }
        let coverage = enriched < total ? "store data covers your \(enriched) most-played games · " : ""
        return "\(coverage)prices/genres are today's store data · hours are lifetime, not monthly."
    }

    // MARK: states

    private var loadingState: some View {
        VStack(spacing: 10) {
            ProgressView()
            Text("Resolving the profile and pulling the library…").font(.system(size: 13)).foregroundStyle(Theme.textMuted)
        }
        .frame(maxWidth: .infinity).padding(.top, 48)
    }

    private var privateState: some View {
        VStack(alignment: .leading, spacing: 8) {
            Image(systemName: "lock.fill").font(.system(size: 24)).foregroundStyle(Theme.textMuted)
            Text("This profile's game details are private.").font(.system(size: 15, weight: .medium))
            Text("In Steam → Profile → Edit Profile → Privacy Settings, set “Game details” to Public, then Unwrap again. Nothing else is needed.")
                .font(.system(size: 13)).foregroundStyle(Theme.textSecondary).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(.top, 24)
    }

    private func errorState(_ message: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Image(systemName: "exclamationmark.triangle").font(.system(size: 24)).foregroundStyle(Theme.bad)
            Text(message).font(.system(size: 14)).foregroundStyle(Theme.textSecondary).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(.top, 32)
    }

    private var emptyPrompt: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Unwrap a Steam library").font(.system(size: 18, weight: .medium))
            Text("Type a SteamID, a vanity name, or a full profile URL and hit Unwrap.")
                .font(.system(size: 14)).foregroundStyle(Theme.textSecondary)
            Button("Load the demo library") { Task { await model.loadDemo() } }.buttonStyle(.bordered)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(.top, 28)
    }
}

struct LensRowView: View {
    let row: LensRowData

    var body: some View {
        HStack(spacing: 12) {
            Text("\(row.rank)")
                .font(.system(size: 12)).foregroundStyle(Theme.textMuted)
                .frame(width: 20, alignment: .trailing).monospacedDigit()
            VStack(alignment: .leading, spacing: 6) {
                Text(row.name).font(.system(size: 14)).foregroundStyle(Theme.textPrimary).lineLimit(1)
                StatBar(fraction: row.fraction, color: Theme.barColor(row.stat.tone))
            }
            VStack(alignment: .trailing, spacing: 1) {
                Text(row.stat.big)
                    .font(.system(size: 15, weight: .medium)).foregroundStyle(Theme.textColor(row.stat.tone)).monospacedDigit()
                Text(row.stat.sub).font(.system(size: 11.5)).foregroundStyle(Theme.textMuted)
            }
            .frame(width: 112, alignment: .trailing)
        }
        .padding(.horizontal, 12).padding(.vertical, 10)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 10))
    }
}

struct BarRowView: View {
    let bar: BarDatum

    var body: some View {
        HStack(spacing: 12) {
            HStack(spacing: 7) {
                if let symbol = bar.symbol { Image(systemName: symbol).foregroundStyle(Theme.textSecondary) }
                Text(bar.label).font(.system(size: 14)).foregroundStyle(Theme.textPrimary)
            }
            .frame(width: 150, alignment: .leading)
            StatBar(fraction: bar.fraction, color: Theme.accent)
            Text(bar.detail)
                .font(.system(size: 12)).foregroundStyle(Theme.textSecondary)
                .frame(width: 100, alignment: .trailing).monospacedDigit()
        }
        .padding(.horizontal, 12).padding(.vertical, 10)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 10))
    }
}
