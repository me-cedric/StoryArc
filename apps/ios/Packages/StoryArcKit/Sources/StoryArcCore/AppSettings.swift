public import Foundation

/// Everything Settings holds that is not per-shelf and not per-source.
///
/// Deliberately small. `settings-and-about` names seven groups, and most of them own
/// nothing of their own: Sources belongs to the connectors, Downloads to
/// `offline-downloads`, Reading defaults to ``ShelfMemory``'s per-scope defaults, and
/// Privacy has nothing to toggle at all — its whole point is that the app has no
/// backend to opt out of. What is left is this.
///
/// One value type rather than four keys, for the reason ``ShelfMemory`` is one blob:
/// a screen that reads five settings to draw one row should read them together, and a
/// reset should be an assignment rather than four deletions.
public struct AppSettings: Sendable, Equatable, Codable {
    /// Light, dark, or whatever the device says. Defaults to the device.
    public var appearance: AppearanceMode

    /// A BCP-47 tag, or `nil` to follow the system.
    ///
    /// `localization` requires the app to follow the system language and to allow an
    /// override; `nil` is the difference between "the reader has not chosen" and "the
    /// reader chose the language the system happens to be set to today".
    public var language: String?

    /// Whether tapping the side of a page turns it.
    ///
    /// `page-transitions`: each zone is a third of the width, and with this off "a tap
    /// anywhere toggles the chrome, and no tap turns a page" — every other trigger still
    /// works. **On by default**, because tapping the side of the page is how most readers
    /// turn one; the sibling above is off by default for the opposite reason.
    ///
    /// A setting at all because a tap on a page is not always a turn: a reader panning a
    /// zoomed page, or using a stylus, is doing something else with the same gesture.
    public var turnPagesByTappingTheEdges: Bool

    /// Whether the reading theme follows the app's appearance.
    ///
    /// Off by default, because `settings-and-about` is explicit that the two are
    /// separate: "a dark app chrome with a paper-white page is a legitimate
    /// preference". This is the "single opt-in setting" the same requirement then
    /// allows for readers who want them linked.
    public var linkReadingThemeToAppearance: Bool

    /// The reading theme ``linkReadingThemeToAppearance`` adopts for a light appearance.
    ///
    /// `ebook-reader` / *Theme follows appearance*: the reader switches "between the light
    /// and dark reading themes the reader chose as their pair, not to an arbitrary default".
    /// Defaults to Paper, which is what the link used before the pair was a setting.
    public var lightReadingTheme: ThemePreset

    /// The reading theme ``linkReadingThemeToAppearance`` adopts for a dark appearance.
    ///
    /// Defaults to Quiet, for the same reason ``lightReadingTheme`` defaults to Paper.
    public var darkReadingTheme: ThemePreset

    /// `offline-downloads`: downloads "pause and state that they are waiting for Wi-Fi" on
    /// cellular, and resume when it returns. Off by default, because a reader who has not
    /// asked for the restriction did not ask to be stopped either.
    public var downloadOverWifiOnly: Bool

    /// The most disk downloads may take, in bytes, or nil for no bound.
    ///
    /// `offline-downloads`: at the limit the app "stops downloading … and offers to remove
    /// finished publications to make room". A bound nobody set is not a bound.
    public var maximumDownloadBytes: Int64?

    /// `offline-downloads`: with this on, finishing a publication removes its download,
    /// "its progress is kept, and the removal is undoable for 10 seconds".
    public var removeDownloadsAfterFinishing: Bool

    /// Whether the app may ask an open catalogue for a cover it has no other way to find.
    ///
    /// False until a reader turns it on, and the default is the requirement rather than a
    /// taste: `cover-art` says the app "SHALL NOT request a cover from any third party until
    /// a reader turns the lookup on", and AGENTS.md non-negotiable 2 says data leaves the
    /// device only to sources the user configured. ``CoverLookupProvider`` names the three
    /// that would be asked.
    public var lookUpMissingCovers: Bool

    /// Whether the comic reader moves through the panels of a page, each as large as the screen
    /// allows. Off until a reader turns it on, and not synced: it describes how one device is read.
    /// An older stored file lacks the field and reads off.
    public var panelByPanel: Bool

    public init(
        appearance: AppearanceMode = .system,
        language: String? = nil,
        turnPagesByTappingTheEdges: Bool = true,
        linkReadingThemeToAppearance: Bool = false,
        lightReadingTheme: ThemePreset = .paper,
        darkReadingTheme: ThemePreset = .quiet,
        downloadOverWifiOnly: Bool = false,
        maximumDownloadBytes: Int64? = nil,
        removeDownloadsAfterFinishing: Bool = false,
        lookUpMissingCovers: Bool = false,
        panelByPanel: Bool = false
    ) {
        self.appearance = appearance
        self.language = language
        self.turnPagesByTappingTheEdges = turnPagesByTappingTheEdges
        self.linkReadingThemeToAppearance = linkReadingThemeToAppearance
        self.lightReadingTheme = lightReadingTheme
        self.darkReadingTheme = darkReadingTheme
        self.downloadOverWifiOnly = downloadOverWifiOnly
        self.maximumDownloadBytes = maximumDownloadBytes
        self.removeDownloadsAfterFinishing = removeDownloadsAfterFinishing
        self.lookUpMissingCovers = lookUpMissingCovers
        self.panelByPanel = panelByPanel
    }

    /// Decodes what is there and defaults what is not.
    ///
    /// Swift's synthesised decoder fails on a missing key even where the property has a
    /// default, so a build that adds a setting could not read what an earlier build
    /// wrote. Losing a reader's settings is a poor trade for a stricter decoder.
    public init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.init(
            appearance: try container.decodeIfPresent(AppearanceMode.self, forKey: .appearance)
                ?? .system,
            language: try container.decodeIfPresent(String.self, forKey: .language),
            turnPagesByTappingTheEdges: try container.decodeIfPresent(
                Bool.self, forKey: .turnPagesByTappingTheEdges
            ) ?? true,
            linkReadingThemeToAppearance: try container.decodeIfPresent(
                Bool.self, forKey: .linkReadingThemeToAppearance
            ) ?? false,
            lightReadingTheme: try container.decodeIfPresent(
                ThemePreset.self, forKey: .lightReadingTheme
            ) ?? .paper,
            darkReadingTheme: try container.decodeIfPresent(
                ThemePreset.self, forKey: .darkReadingTheme
            ) ?? .quiet,
            downloadOverWifiOnly: try container.decodeIfPresent(
                Bool.self, forKey: .downloadOverWifiOnly
            ) ?? false,
            maximumDownloadBytes: try container.decodeIfPresent(
                Int64.self, forKey: .maximumDownloadBytes
            ),
            removeDownloadsAfterFinishing: try container.decodeIfPresent(
                Bool.self, forKey: .removeDownloadsAfterFinishing
            ) ?? false,
            // Absent means off, which is the same answer a reader who has never opened the
            // setting gives. An older file must never read as consent.
            lookUpMissingCovers: try container.decodeIfPresent(
                Bool.self, forKey: .lookUpMissingCovers
            ) ?? false,
            panelByPanel: try container.decodeIfPresent(Bool.self, forKey: .panelByPanel) ?? false
        )
    }

    /// What a reset returns to.
    ///
    /// `settings-and-about` requires a reset to state that "sources, downloads, and
    /// reading progress are not affected", and this type is why that statement is true
    /// rather than merely promised: it holds none of them.
    public static let defaults = AppSettings()
}
