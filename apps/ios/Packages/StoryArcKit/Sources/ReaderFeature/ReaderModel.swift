public import CoreGraphics
public import Foundation

public import SwiftUI

public import Formats
public import Persistence
public import Playback
public import StoryArcCore

/// One publication, open for reading.
///
/// Holds the page list, the current position, and a small window of decoded
/// pages. `comic-reader` requires a turn to be immediate, which means the next
/// page has to be decoded before it is asked for — so this keeps neighbours warm
/// and drops what has scrolled away.
///
/// `@MainActor` because it is view state. Decoding happens off it.
@MainActor
@Observable
public final class ReaderModel {
    public let publication: Publication
    // `internal(set)`, not `private(set)`: ``applyOpenedArchive(_:)`` sets this from
    // `ReaderAdoption.swift`, for the reader opened directly from a copy that just landed.
    public internal(set) var pages: [PageEntry] = []
    // `internal(set)`, not `private(set)`: `go(to:)` sets it from `ReaderDecoding.swift`
    // now, beside the tracking a page turn resets — this file is at its line cap.
    public internal(set) var currentIndex = 0
    /// Counts the opens that have settled `currentIndex`, so the pager can follow a resume.
    public internal(set) var openCount = 0
    /// Set when the publication could not be opened at all.
    ///
    /// `internal(set)`: ``ReaderAdoption.swift`` clears this when the local copy it was
    /// waiting for turns out not to open either.
    public internal(set) var failure: String?
    /// Whether ``failure`` is the source out of reach, drawn grey, not as an error.
    public internal(set) var failureIsOffline = false

    /// Set when a streamed open failed only because the bytes are not all here yet, and the
    /// download for this address has not itself failed. `offline-downloads`' *Reading while
    /// downloading*: this is not `failure` — it is replaced by the copy that lands, in
    /// `ReaderAdoption.swift`, which is also what sets and clears it.
    public internal(set) var isWaitingForDownload = false

    /// The word owed for a voice this reader's opening stopped. D18. See ``ReaderVoiceHandover``,
    /// which arms it from ``open(maxPixelSize:)``; the view takes it.
    public var voiceStopped: VoiceStoppedNotice = .none

    /// Entries that looked like pages and could not be read at all.
    ///
    /// `publication-formats`: a corrupt archive opens "whatever pages it can read and
    /// states how many were skipped, rather than refusing the whole publication". The
    /// archive counts them; this is where the reader can say so.
    ///
    /// `internal(set)`: ``applyOpenedArchive(_:)`` sets this from `ReaderAdoption.swift` too.
    public internal(set) var skippedPageCount = 0

    /// Pages that take the width of two.
    ///
    /// `comic-reader` shows such a page alone rather than pairing it with a neighbour.
    /// Two sources, answering different halves of the same question: `ComicInfo`
    /// *declares* spreads and is believed outright, and a page that decoded wider than
    /// it is tall is one whether the file says so or not — most CBZs carry no metadata
    /// at all, so a declaration alone would find nothing in the common case.
    ///
    /// Grows as pages decode, which means a landscape layout can regroup itself a few
    /// pages ahead of the reader. That is what "detected" means; the reader keeps its
    /// *page* across the regrouping rather than its slot, so nothing moves under it.
    ///
    /// `internal(set)`: ``applyOpenedArchive(_:)`` sets this from `ReaderAdoption.swift` too.
    public internal(set) var wideIndices: Set<Int> = []

    /// How many pages to keep decoded, and in which direction.
    ///
    /// Starts at the window `comic-reader` asks for and narrows when the system says
    /// memory is short — see ``noteMemoryPressure(_:)``. A `var` for that reason: the
    /// spec's floor is a floor for normal conditions, not for the moment the system is
    /// choosing a process to end.
    var prefetch = PrefetchWindow.full

    var decoded: [Int: CGImage] = [:]

    // Internal, not private, for both of these: the thumbnail half of this type lives in
    // another file, and `private` is file-scoped.

    /// Small versions of pages, for the thumbnail strip.
    ///
    /// Kept apart from `decoded` because the two have different lifetimes: a page
    /// leaves the reading window as soon as it is three turns away, and a thumbnail
    /// is wanted for as long as the strip is open.
    var thumbnails: [Int: CGImage] = [:]

    /// What this publication's cover brings to its own screens, or `nil` when it
    /// brings none. Derived once, when the publication opens; the reason it is
    /// derived from the cover's *thumbnail* is in ``deriveCoverColours()``.
    public internal(set) var coverColours: CoverColours?

    var archive: (any ComicArchiveReading)?
    /// Set instead of [archive] for a PDF, whose pages are drawn rather than
    /// stored. `ebook-reader` requires a several-hundred-megabyte PDF to render
    /// pages as they are needed, so nothing is rasterised until it is asked for.
    var pdf: PdfPageRenderer?
    /// Where this reader opened from, which is not always a file. Internal rather than
    /// private because ``ReaderModel/adoptTheCopyWhenItArrives()`` lives in another file —
    /// this one is at its line cap — and the address is what tells it whether to watch at all.
    let url: URL
    var maxPixelSize = 2048
    // Internal rather than private: `go(to:)` and its own `record(_:)` live in
    // `ReaderDecoding.swift` now, beside the tracking a page turn resets — see
    // `pageWaitStarted`. This file is at its line cap.
    let progress: ProgressStore?

    /// - Parameters:
    ///   - preferences: where the reading mode is remembered. `nil` in a test.
    ///     `comic-reader`'s mode persistence is word for word `reading-themes`' theme
    ///     persistence — per series, with a global default, and comics independent of
    ///     reflowable — so it is the same store.
    ///   - canCurl: whether this device can render the curl. iOS 26 is the floor
    ///     (ADR-0003) and SwiftUI's shader API predates it, so there is no capability
    ///     to gate on — unlike Android, where `RuntimeShader` arrives at API 33.
    ///
    ///     The frame-rate half of `page-transitions`' requirement is a *runtime*
    ///     question rather than a build-time one: the same shader is fast on one device
    ///     and not on another. ``CurlCapability`` answers that half — it counts the first
    ///     few curls this device draws — and this parameter is narrowed by it, so a caller
    ///     passing `true` means "nothing at build time stops it" rather than "it is fast".
    public init(
        publication: Publication,
        url: URL,
        progress: ProgressStore? = nil,
        preferences: ReaderPreferences? = nil,
        canCurl: Bool = true,
        // Injectable for `ReaderVoiceHandoverTests`. See ``ReaderVoiceHandover``.
        centre: PlayerCentre = .shared
    ) {
        self.publication = publication
        self.url = url
        self.progress = progress
        self.preferences = preferences
        // D11: what the device has proved about itself narrows what the build believes.
        // `page-transitions` requires the reader's *stored* choice to survive a device that
        // cannot honour it, and `TransitionChoices` is what keeps it — nothing here writes it.
        self.canCurl = canCurl && !CurlCapability().cannotCurl
        self.centre = centre
        self.shelf = ShelfMemory.shelf(series: publication.series, identity: publication.id)
        self.settings = preferences?.themes().theme(for: .fixedLayout, shelf: shelf)
            ?? ShelfSettings()
    }

    /// What this shelf is read with.
    public private(set) var settings: ShelfSettings

    @ObservationIgnored let preferences: ReaderPreferences?
    @ObservationIgnored lazy var pendingScrollRestore = preferences?.scrollOffsets().entry(for: publication.identity)
    @ObservationIgnored private let canCurl: Bool
    @ObservationIgnored private let shelf: String
    @ObservationIgnored private let centre: PlayerCentre

    /// Whether the earliest decoded pages read as a webtoon. See `EarlyPageTallness`.
    @ObservationIgnored private var earlyTallness = EarlyPageTallness()

    /// Which transition rows to offer, which of them cannot run, and what runs instead.
    ///
    /// - Parameter reduceMotion: read from the environment by the view, because that is
    ///   where a SwiftUI accessibility setting lives and where a change to it arrives.
    ///   `page-transitions` requires turning it off mid-session to restore the chosen
    ///   mode without reopening the reader, which is exactly what an environment read
    ///   gives for free.
    /// - Parameter isBookPosture: a half-open fold held upright. A curl across it draws a crease
    ///   the shader cannot model, so Curl is withheld there (`foldables-and-iphone-duo` D4).
    public func transitions(reduceMotion: Bool, isBookPosture: Bool = false) -> TransitionChoices {
        TransitionChoices(
            chosen: settings.transition,
            axis: settings.scrollAxis ?? impliedAxis,
            reduceMotion: reduceMotion,
            canCurl: canCurl && !isBookPosture
        )
    }

    /// The axis the publication implies, until the reader overrides it.
    ///
    /// Measured from the first few decoded pages rather than declared: a webtoon
    /// rarely says it is one, and `comic-reader` recognises it by pages "materially
    /// taller than they are wide". See `EarlyPageTallness` for why more than the first
    /// page.
    private var impliedAxis: ScrollAxis {
        ScrollAxis.implied(
            isReflowable: false,
            isTall: earlyTallness.tallestRatio >= ScrollAxis.tallnessThreshold,
            // A comic's own reading direction is across the page, which is what makes
            // horizontal the implied axis for anything that is not a strip.
            declaresHorizontal: true
        )
    }

    /// The colour behind the page, and only behind it.
    ///
    /// `reading-themes`: a custom background "applies to the area around the page and not
    /// to the page itself, because tinting artwork is not a reading preference". So this is
    /// the matte, the artwork is drawn over it untouched, and a *preset* does not reach
    /// here at all — a preset is a typographic theme and its paper colour means nothing
    /// behind a page of artwork. Only a colour the reader chose explicitly applies.
    ///
    /// Black otherwise, which is what a comic is read against.
    public var matte: Color {
        guard let hex = settings.theme.custom?.background else { return .black }
        return Color(hex: hex) ?? .black
    }

    /// Reader-local screen brightness, 0…1, or `nil` for the device's own. See
    /// `ReaderBrightness.swift` for why each boundary of the session needs its own moment.
    public var brightness: Double?

    // Internal rather than private: ``chooseMatte(_:)`` lives in `ReaderMatte.swift`, and the
    // rest of the per-series `choose` family now lives in `ReaderModel+ChosenSettings.swift`,
    // beside the matte logic it shares with `ReadingDefaults` — this file is at its line cap.
    func remember(_ new: ShelfSettings) {
        settings = new
        guard let preferences else { return }
        preferences.save(
            preferences.themes().remembering(new, for: .fixedLayout, shelf: shelf)
        )
    }

    /// Records what a decoded page's shape tells us: the implied axis, and whether the
    /// page is a spread.
    ///
    /// The axis is taken from the first few pages, not declared — a webtoon rarely
    /// declares itself and waiting for the tallest page of the whole run means waiting
    /// for the whole publication. Wideness is per page, because that is the question
    /// being asked about each one.
    func noteDecoded(_ image: CGImage, at index: Int) {
        if image.width > 0 {
            earlyTallness.note(ratio: Double(image.height) / Double(image.width), at: index)
        }
        // `PageDecoder.isSpread`'s 1.2 margin, per D27: a page one percent wider than tall
        // from a slight scan skew is still portrait.
        let size = CGSize(width: CGFloat(image.width), height: CGFloat(image.height))
        if PageDecoder.isSpread(size) { wideIndices.insert(index) }
    }

    /// The direction the reader turns pages in.
    ///
    /// The publication's own — from `ComicInfo` or the language — until the reader
    /// overrules it. `comic-reader` lets them, because metadata is often wrong about
    /// this and a manga tagged left-to-right is unreadable; the override is "remembered
    /// for the series", so it is kept where every other per-series decision is kept
    /// rather than against this one file.
    public var readingDirection: ReadingDirection {
        settings.readingDirection ?? publication.readingDirection
    }

    public var currentPage: PageEntry? {
        pages.indices.contains(currentIndex) ? pages[currentIndex] : nil
    }

    /// Opens the publication and decodes the first page.
    ///
    /// Whatever happens, this leaves the reader in a state it can be got out of. A
    /// publication with no pages used to show the loading spinner for ever: the chrome
    /// timed out after four seconds and left a black screen with no close button, and the
    /// only way back to the library was to force-quit the app.
    /// - Parameter downloadStore: where a failed stream checks whether to wait rather than
    ///   fail — see ``ReaderModel/isAwaitingDownload(for:store:)``. Defaulted to the app's own
    ///   store; a test passes its own isolated one.
    public func open(maxPixelSize: Int, downloadStore: DownloadStore = DownloadStore()) async {
        self.maxPixelSize = maxPixelSize
        // D18. Asked before anything else opens, so a session already speaking is ended and
        // its position written before this one draws a page. See ``ReaderVoiceHandover``.
        if let notice = ReaderVoiceHandover.displaceIfNeeded(opening: publication.id, centre: centre) {
            voiceStopped = notice
        }
        if publication.format == .pdf {
            await openPDF()
            noteIfEmpty()
            return
        }
        do {
            // Wrapped, always: `AdoptingArchive` can change where its bytes come from, and a
            // publication opened by streaming has to be able to take the local copy when it
            // lands — see ``ReaderModel/adoptTheCopyWhenItArrives()``. Wrapping a local file
            // too costs one indirection per page read and keeps one shape above this line.
            await applyOpenedArchive(try await ComicArchiveOpener.open(fileAt: url))
        } catch let error as ComicArchiveError {
            if Self.isAwaitingDownload(for: url, store: downloadStore) {
                isWaitingForDownload = true
            } else {
                failure = Self.sentence(for: error)
            }
        } catch {
            if Self.isAwaitingDownload(for: url, store: downloadStore) {
                isWaitingForDownload = true
            } else {
                noteOpenFailure(error)
            }
        }
        noteIfEmpty()
    }

    /// Says so when a publication opened and turned out to hold nothing.
    ///
    /// A container can be perfectly well-formed and contain no pages this app can decode —
    /// a fixed-layout EPUB of text, an archive of files that are not images. Nothing threw,
    /// so there is no error to report, and the honest answer is that there is nothing here
    /// rather than a spinner that never stops.
    private func noteIfEmpty() {
        guard failure == nil, !isWaitingForDownload, pages.isEmpty else { return }
        failure = String(localized: "reader.empty", bundle: .module.inChosenLanguage, locale: .storyArc)
    }

    /// Opens a PDF.
    ///
    /// Its own path because a PDF has no entries to list: the page list is the page
    /// *count*, and each entry gives the pager something to count and to label. A recorded
    /// position still wins over page one, exactly as it does for an archive.
    private func openPDF() async {
        do {
            let reader = try PdfPageRenderer(url: url)
            pdf = reader
            pages = (0..<reader.pageCount).map { index in
                PageEntry(path: String(index + 1))
            }
            await pullFromServer()
            // Finished reopens at page one, exactly as an archive does.
            if let recorded = try? await progress?.progress(for: publication.identity),
               !recorded.isFinished, currentIndex == 0, // not when the reader has already turned
               case let .page(index, _) = recorded.position,
               pages.indices.contains(index) {
                currentIndex = index
            }
            openCount += 1
            await warm(around: currentIndex)
            await deriveCoverColours()
        } catch {
            readerOpenLog.error("open failed: \(error, privacy: .public)")
            failure = String(localized: "reader.cannotOpen", bundle: .module.inChosenLanguage, locale: .storyArc)
        }
    }

    /// The decoded page at an index, if it is ready.
    public func image(at index: Int) -> CGImage? { decoded[index] }

    /// Whether a page failed to decode, as opposed to not being ready yet.
    public func isUnavailable(at index: Int) -> Bool {
        Self.isUnavailable(
            attempted: attempted.contains(index),
            isReading: reading.contains(index),
            isDecoded: decoded[index] != nil
        )
    }

    /// The rule behind ``isUnavailable(at:)``, lifted so a test can hold it.
    ///
    /// A page is marked attempted *before* its read begins, so a read still under way is
    /// attempted and not decoded, and PDFKit mapping a very large file keeps it there for
    /// seconds. That is waiting, not failing: the loading state is drawn until the read ends,
    /// and the problem sentence only after it has ended without an image.
    static func isUnavailable(attempted: Bool, isReading: Bool, isDecoded: Bool) -> Bool {
        attempted && !isReading && !isDecoded
    }

    var attempted: Set<Int> = []

    /// The pages with a read under way. See `go(to:)`.
    var reading: Set<Int> = []

    /// The codec of each page that was attempted and refused. See ``codecName(at:)``.
    var refusedCodecs: [Int: String] = [:]

    /// A page held at the resolution a zoom asked for.
    ///
    /// One page at a time, on purpose: the reader is looking at one, and a second copy
    /// of a 2000×3000 scan is 24 MB that the prefetch window has already budgeted for
    /// something else.
    struct ZoomedPage {
        let index: Int
        /// What it was decoded at, so an unchanged pinch does not decode it again.
        let pixelSize: Int
        let image: CGImage
    }

    var zoomed: ZoomedPage?

    /// When the page currently on screen started waiting for bytes it does not have —
    /// set when a read for it begins, or when the reader turns to a page whose read is
    /// already under way, and cleared when that read ends. `network-share`'s 2 s notice
    /// counts from here. See `ReaderDecoding.swift`'s `decode(_:)` and `go(to:)`.
    public internal(set) var pageWaitStarted: Date?

    /// When the page currently on screen began the wait that its first failed read ended,
    /// kept apart from `pageWaitStarted` so a retry does not restart the 60 s clock.
    /// Cleared only once that page decodes or is permanently refused — either of which
    /// ends the wait this exists to time.
    public internal(set) var pageFailingSince: Date?

    /// What `NetworkNotice` counts from: the current page's own trouble, whichever began
    /// first — its very first read, still open, or a failure since a read against it.
    /// `nil` while the page on screen has none.
    public var pageBlockedSince: Date? { pageFailingSince ?? pageWaitStarted }
}
