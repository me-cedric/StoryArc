public import Foundation

internal import CryptoKit

/// The name KOReader gives a book on a sync server: `util.partialMD5`.
///
/// MD5 over up to twelve samples of 1024 bytes, at offsets 256, 1024, 4096 and so on by
/// factors of four. The walk stops at the first sample the file cannot give. A file under 256
/// bytes therefore names as the MD5 of nothing, which is what KOReader does too.
/// Android's `KosyncDocumentId` is the same walk.
public enum KosyncDocumentID {

    /// The offsets KOReader reads: `1024 << (2 * i)` for `i` in -1...10.
    private static let offsets = [256] + (0...10).map { 1024 << (2 * $0) }

    /// `read` answers the bytes at an offset, or nil or empty past the end of the file. It
    /// takes a ranged read so an SMB or HTTP file is named without a full transfer.
    public static func make(read: (_ offset: Int, _ length: Int) throws -> Data?) rethrows -> String {
        var digest = Insecure.MD5()
        for offset in offsets {
            guard let sample = try read(offset, 1024), !sample.isEmpty else { break }
            digest.update(data: sample)
        }
        return digest.finalize().map { String(format: "%02x", $0) }.joined()
    }

    public static func make(data: Data) -> String {
        make { offset, length in
            guard offset < data.count else { return nil }
            return data.subdata(in: offset..<min(data.count, offset + length))
        }
    }
}
