import SwiftUI

struct ContentView: View {
    @StateObject private var model = ExplorerModel()

    var body: some View {
        ExplorerView(model: model)
            .background(Theme.ground)
            .task { await model.loadInitial() }
    }
}
