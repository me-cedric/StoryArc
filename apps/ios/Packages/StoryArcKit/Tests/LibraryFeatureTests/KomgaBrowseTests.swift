import Foundation
import Testing

@testable import Komga
@testable import LibraryFeature

private func book(
    _ id: String, page: Int? = nil, completed: Bool = false, status: String = "READY"
) throws -> KomgaBook {
    let progress = page.map { #","readProgress":{"page":\#($0),"completed":\#(completed)}"# } ?? ""
    let json = #"{"id":"\#(id)","name":"\#(id)","media":{"status":"\#(status)","pagesCount":20}\#(progress)}"#
    return try JSONDecoder().decode(KomgaBook.self, from: Data(json.utf8))
}

private func page(_ ids: [String], number: Int, last: Bool) throws -> KomgaPage<KomgaSeries> {
    let rows = ids.map { #"{"id":"\#($0)","name":"\#($0)"}"# }.joined(separator: ",")
    let json = #"{"content":[\#(rows)],"number":\#(number),"last":\#(last),"totalElements":9}"#
    return try JSONDecoder().decode(KomgaPage<KomgaSeries>.self, from: Data(json.utf8))
}

@Suite("Komga browsing")
struct KomgaBrowseTests {
    @Test("Continue opens the first book that is not read, at the page Komga reports")
    func continueTarget() throws {
        let books = try [book("a", page: 20, completed: true), book("b", page: 7), book("c")]
        #expect(KomgaBooks.continueTarget(in: books)?.id == "b")
        #expect(KomgaBooks.state(of: books[1]) == .inProgress(page: 7))
        #expect(KomgaBooks.state(of: books[2]) == .unread)
        #expect(KomgaBooks.continueTarget(in: [books[0]]) == nil)
    }

    @Test("Continue skips a book the server cannot read")
    func skipsUnservable() throws {
        let books = try [book("a", status: "ERROR"), book("b")]
        #expect(KomgaBooks.continueTarget(in: books)?.id == "b")
    }

    @MainActor
    @Test("A list asks for the next page only when told, and stops at the last")
    func paging() async throws {
        let asked = Asked()
        let pager = KomgaPager<KomgaSeries> { number in
            await asked.add(number)
            return try page(number == 0 ? ["a", "b"] : ["b", "c"], number: number, last: number == 1)
        }
        await pager.loadNext()
        #expect(pager.items.map(\.id) == ["a", "b"] && pager.hasMore)
        await pager.loadNext()
        // The repeated row is shown once.
        #expect(pager.items.map(\.id) == ["a", "b", "c"] && !pager.hasMore)
        await pager.loadNext()
        #expect(await asked.pages == [0, 1])
    }

    @MainActor
    @Test("A failed page keeps what arrived and asks for the same page again")
    func failureRetriesTheSamePage() async throws {
        let asked = Asked()
        let pager = KomgaPager<KomgaSeries> { number in
            await asked.add(number)
            if number == 1, await asked.pages.filter({ $0 == 1 }).count == 1 { throw KomgaError.unreachable }
            return try page(["p\(number)"], number: number, last: number == 1)
        }
        await pager.loadNext()
        await pager.loadNext()
        #expect(pager.failure != nil && pager.items.map(\.id) == ["p0"] && pager.hasMore)
        await pager.loadNext()
        #expect(pager.failure == nil && pager.items.map(\.id) == ["p0", "p1"])
        #expect(await asked.pages == [0, 1, 1])
    }

    @Test("A refused secret and a silent server are said apart, and a 404 on lists is its own sentence")
    func messages() {
        let refused = KomgaMessage.of(KomgaError.unauthorized, source: "Home")
        let silent = KomgaMessage.of(KomgaError.unreachable, source: "Home")
        #expect(refused != silent)
        #expect(KomgaMessage.ofLists(KomgaError.routeMissing(path: "v1/readlists"), source: "Home") != silent)
        #expect(KomgaMessage.ofLists(KomgaError.unreachable, source: "Home") == silent)
    }
}

private actor Asked {
    private(set) var pages: [Int] = []
    func add(_ page: Int) { pages.append(page) }
}
