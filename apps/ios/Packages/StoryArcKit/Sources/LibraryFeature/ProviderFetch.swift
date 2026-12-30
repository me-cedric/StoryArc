public import Foundation
public import StoryArcCore

/// What a storage provider says about one file.
enum ProviderFileState: Equatable, Sendable {
    /// The device holds the bytes.
    case local
    /// The provider holds them and has not been asked, or has not started.
    case remote
    /// The provider is fetching them. `fraction` is nil when it does not say how far.
    case downloading(fraction: Double?)
    /// The provider gave up. `offline` is true when the cause is no connection.
    case failed(offline: Bool)
}

/// The provider calls the fetch needs, so a test can answer them without a provider.
protocol ProviderFiles: Sendable {
    func state(of url: URL) -> ProviderFileState
    func startDownload(of url: URL) throws
}

enum ProviderFetchOutcome: Equatable, Sendable {
    case ready
    case offline
    case failed
}

/// `local-library`, *Items that a provider has not downloaded*: ask the provider for the file and
/// wait until the device holds it, reporting how far it is. The wait has an end: a provider that
/// neither progresses nor fails is reported as failed, so the reader is never left on a spinner.
enum ProviderFetch {
    static func materialise(
        _ url: URL,
        provider: ProviderFiles = SystemProviderFiles(),
        poll: Duration = .milliseconds(300),
        patience: Duration = .seconds(90),
        progress: @Sendable (Double?) async -> Void = { _ in }
    ) async -> ProviderFetchOutcome {
        if provider.state(of: url) == .local { return .ready }
        do { try provider.startDownload(of: url) } catch {
            return Self.isOffline(error) ? .offline : .failed
        }
        var waited: Duration = .zero
        var best = -1.0
        while waited < patience {
            guard !Task.isCancelled else { return .failed }
            switch provider.state(of: url) {
            case .local: return .ready
            case let .failed(offline): return offline ? .offline : .failed
            case let .downloading(fraction):
                if let fraction, fraction > best { best = fraction; waited = .zero }
                await progress(fraction)
            case .remote:
                break
            }
            try? await Task.sleep(for: poll)
            waited += poll
        }
        return .failed
    }

    static func isOffline(_ error: Error) -> Bool {
        let code = (error as NSError).code
        return (error as? URLError)?.code == .notConnectedToInternet
            || code == NSURLErrorNotConnectedToInternet || code == NSUbiquitousFileUnavailableError
    }
}

/// iCloud Drive, through the calls Foundation gives every ubiquitous item.
struct SystemProviderFiles: ProviderFiles {
    func state(of url: URL) -> ProviderFileState {
        let keys: Set<URLResourceKey> = [.ubiquitousItemDownloadingStatusKey, .ubiquitousItemDownloadingErrorKey]
        guard let values = try? url.resourceValues(forKeys: keys) else {
            return FileManager.default.fileExists(atPath: url.path) ? .local : .remote
        }
        if let error = values.ubiquitousItemDownloadingError {
            return .failed(offline: ProviderFetch.isOffline(error))
        }
        switch values.ubiquitousItemDownloadingStatus {
        case nil, .current?, .downloaded?: return FileManager.default.fileExists(atPath: url.path) ? .local : .remote
        default: return .downloading(fraction: nil)
        }
    }

    func startDownload(of url: URL) throws {
        try FileManager.default.startDownloadingUbiquitousItem(at: url)
    }
}

/// What the app layer gets back from opening a row the provider holds.
public enum ProviderOpening: Equatable, Sendable {
    case opened(Publication, URL)
    case failed(String)
}

extension LibraryModel {
    /// Fetches a provider's item as a job on the activity list, then answers with the row to open.
    /// The offline case names itself; the library stays browsable either way.
    public func openProviderItem(_ publication: Publication) async -> ProviderOpening {
        await openProviderItem(publication, provider: SystemProviderFiles())
    }

    func openProviderItem(_ publication: Publication, provider: ProviderFiles) async -> ProviderOpening {
        guard let url = location(of: publication) else { return .failed(ProviderText.failed) }
        let job = "provider-fetch-\(publication.id)"
        activity.start(ActivityJob(
            id: job, kind: .openFetch, title: publication.displayTitle, step: ProviderText.fetching,
            progress: .indeterminate, state: .running
        ))
        let outcome = await ProviderFetch.materialise(url, provider: provider) { fraction in
            guard let fraction else { return }
            await MainActor.run { self.activity.update(job, progress: .fraction(fraction)) }
        }
        switch outcome {
        case .ready:
            activity.finish(job)
            var row = publication
            row.providerState = nil
            markOnDevice(row)
            return .opened(row, url)
        case .offline:
            activity.fail(job, reason: ProviderText.offline)
            return .failed(ProviderText.offline)
        case .failed:
            activity.fail(job, reason: ProviderText.failed)
            return .failed(ProviderText.failed)
        }
    }

    /// The row stops saying "not on this device" once the device has the file.
    func markOnDevice(_ row: Publication) {
        guard let index = publications.firstIndex(where: { $0.id == row.id }) else { return }
        publications[index].providerState = nil
        rebuild()
    }
}

enum ProviderText {
    static var fetching: String { text("activity.provider.fetching") }
    static var offline: String { text("provider.offline") }
    static var failed: String { text("provider.failed") }

    private static func text(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .module.inChosenLanguage, locale: .storyArc)
    }
}
