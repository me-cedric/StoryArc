import Foundation

internal import Kavita

/// Why a chapter did not open. A closed set, so every reason owes the reader its own sentence.
///
/// One sentence, "the server did not send it", used to stand for all of these. The Android
/// twin is `EntryFailure`, with one more case, `OutOfMemory`, that a transfer to a file
/// cannot raise on this platform.
enum EntryFailure: Sendable, Equatable, CaseIterable {
    case unreachable
    case refused
    case notFound
    case outOfSpace
    case interrupted
    case unreadable

    private static let unreachableCodes: Set<URLError.Code> = [
        .cannotFindHost, .cannotConnectToHost, .timedOut, .notConnectedToInternet,
        .dnsLookupFailed, .secureConnectionFailed,
    ]

    init(_ error: any Error) {
        switch error {
        case KavitaError.keyRejected, KavitaError.untrusted:
            self = .refused
        case let KavitaError.http(status):
            self = switch status {
            case 401, 403: .refused
            case 404: .notFound
            default: .unreachable
            }
        case is KavitaError:
            self = .unreachable
        case let cocoa as CocoaError where cocoa.code == .fileWriteOutOfSpace:
            self = .outOfSpace
        case let posix as POSIXError where posix.code == .ENOSPC:
            self = .outOfSpace
        case let url as URLError:
            self = Self.unreachableCodes.contains(url.code) ? .unreachable : .interrupted
        default:
            self = .interrupted
        }
    }

    /// The alert titles: which entry did not open, and which list did not load.
    static func openTitle(_ name: String) -> String {
        String(localized: "kavita.open.failed \(name)", bundle: .module.inChosenLanguage, locale: .storyArc)
    }

    static func listTitle(_ name: String) -> String {
        String(localized: "kavita.list.failed \(name)", bundle: .module.inChosenLanguage, locale: .storyArc)
    }

    /// The reader's sentence, naming the server where the reason is about the server.
    func message(server: String) -> String {
        return switch self {
        case .unreachable:
            String(localized: "kavita.open.unreachable \(server)", bundle: .module.inChosenLanguage, locale: .storyArc)
        case .refused:
            String(localized: "kavita.open.refused \(server)", bundle: .module.inChosenLanguage, locale: .storyArc)
        case .notFound:
            String(localized: "kavita.open.notFound \(server)", bundle: .module.inChosenLanguage, locale: .storyArc)
        case .outOfSpace:
            String(localized: "kavita.open.outOfSpace", bundle: .module.inChosenLanguage, locale: .storyArc)
        case .interrupted:
            String(localized: "kavita.open.interrupted", bundle: .module.inChosenLanguage, locale: .storyArc)
        case .unreadable:
            String(localized: "kavita.open.unreadable \(server)", bundle: .module.inChosenLanguage, locale: .storyArc)
        }
    }
}
