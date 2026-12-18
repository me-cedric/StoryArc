import Foundation
import Testing

@testable import Kosync

/// The document name KOReader makes, `util.partialMD5`.
///
/// Mirrors Android's `KosyncDocumentIdTest`, case for case. The digests come from Python's
/// `hashlib` over the same samples, not from this code.
@Suite("KOReader document name")
struct KosyncDocumentIDTests {

    private func bytes(_ count: Int) -> Data { Data((0..<count).map { UInt8($0 % 251) }) }

    @Test("An empty file is the MD5 of nothing")
    func empty() {
        #expect(KosyncDocumentID.make(data: Data()) == "d41d8cd98f00b204e9800998ecf8427e")
    }

    @Test("A file shorter than the first offset is also the MD5 of nothing")
    func shorterThanFirstOffset() {
        #expect(KosyncDocumentID.make(data: bytes(255)) == "d41d8cd98f00b204e9800998ecf8427e")
    }

    @Test("A short tail after the first offset is one partial sample")
    func partialSample() {
        #expect(KosyncDocumentID.make(data: bytes(300)) == "4b1fca0faf513a2370f20a65e66153f4")
    }

    @Test("Samples at 256 and 1024 are joined, and a read past the end stops the walk")
    func twoSamples() {
        #expect(KosyncDocumentID.make(data: bytes(2000)) == "ad7733ee2d360fc7b624903818126de7")
    }

    @Test("A reader is asked only for the offsets KOReader reads, in order")
    func offsets() {
        var asked: [Int] = []
        _ = KosyncDocumentID.make { offset, length in
            asked.append(offset)
            #expect(length == 1024)
            return Data(count: 1024)
        }
        #expect(asked == [256, 1024, 4096, 16384, 65536, 262_144, 1_048_576, 4_194_304,
                          16_777_216, 67_108_864, 268_435_456, 1_073_741_824])
    }
}
