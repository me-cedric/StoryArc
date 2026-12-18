import AppIntents

import StoryArcCore

/// What Siri, Shortcuts and Spotlight can start, equal to the Android launcher shortcuts.
///
/// `native-experience`, *System actions*. Each intent files the same request in
/// ``QuickActionInbox`` that the home-screen menu does, so it lands where that menu lands and
/// there is no second navigation path. An intent cannot name a book, so the two that start
/// reading ask for the latest one and ``ReadingContinuity`` picks it.

private func fileRequest(_ request: QuickActionRequest) async -> some IntentResult {
    await MainActor.run { QuickActionInbox.shared.receive(request) }
    return .result()
}

struct ContinueReadingIntent: AppIntent {
    static let title: LocalizedStringResource = "intent.continue.title"
    static let openAppWhenRun = true
    func perform() async throws -> some IntentResult { await fileRequest(.latest(audiobook: false)) }
}

struct ResumeAudiobookIntent: AppIntent {
    static let title: LocalizedStringResource = "intent.audiobook.title"
    static let openAppWhenRun = true
    func perform() async throws -> some IntentResult { await fileRequest(.latest(audiobook: true)) }
}

struct OpenLibraryIntent: AppIntent {
    static let title: LocalizedStringResource = "intent.library.title"
    static let openAppWhenRun = true
    func perform() async throws -> some IntentResult { await fileRequest(.library) }
}

struct OpenDownloadsIntent: AppIntent {
    static let title: LocalizedStringResource = "intent.downloads.title"
    static let openAppWhenRun = true
    func perform() async throws -> some IntentResult { await fileRequest(.downloads) }
}

/// The phrases are in `AppShortcuts.xcstrings`, one set for each language.
struct StoryArcShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: ContinueReadingIntent(),
            phrases: ["Continue reading in \(.applicationName)", "Continue my book in \(.applicationName)"],
            shortTitle: "intent.continue.title",
            systemImageName: "book.pages"
        )
        AppShortcut(
            intent: ResumeAudiobookIntent(),
            phrases: ["Resume my audiobook in \(.applicationName)", "Play my audiobook in \(.applicationName)"],
            shortTitle: "intent.audiobook.title",
            systemImageName: "headphones"
        )
        AppShortcut(
            intent: OpenLibraryIntent(),
            phrases: ["Open my library in \(.applicationName)", "Open the library in \(.applicationName)"],
            shortTitle: "intent.library.title",
            systemImageName: "books.vertical"
        )
        AppShortcut(
            intent: OpenDownloadsIntent(),
            phrases: ["Open my downloads in \(.applicationName)", "Show my downloads in \(.applicationName)"],
            shortTitle: "intent.downloads.title",
            systemImageName: "arrow.down.circle"
        )
    }
}
