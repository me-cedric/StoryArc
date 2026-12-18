import Foundation
import Testing

@testable import Audiobookshelf

/// The requests are data: the token travels in a header and never in a URL.
@Suite("Audiobookshelf requests")
struct AudiobookshelfRequestTests {
    private let account = AudiobookshelfAccount(
        address: URL(string: "https://abs.example.test/")!, user: "ann", token: "SECRET-TOKEN-VALUE")

    @Test func everyCallAfterLoginCarriesTheBearerTokenInAHeader() throws {
        let requests = try [
            AbsRequest.libraries(account), AbsRequest.items(account, library: "lib_1", page: 2, size: 20),
            AbsRequest.item(account, id: "li_1"), AbsRequest.cover(account, id: "li_1"),
            AbsRequest.file(account, id: "li_1", ino: "11"), AbsRequest.progress(account, id: "li_1"),
            AbsRequest.push(account, id: "li_1", currentTime: 1, duration: 2, finished: false),
        ]
        for request in requests {
            #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer SECRET-TOKEN-VALUE")
            let url = request.url?.absoluteString ?? ""
            #expect(url.range(of: "SECRET-TOKEN-VALUE") == nil)
        }
    }

    @Test func urlsAreBuiltFromTheDocumentedRoutes() throws {
        #expect(try AbsRequest.items(account, library: "lib_1", page: 2, size: 20).url?.absoluteString
            == "https://abs.example.test/api/libraries/lib_1/items?limit=20&page=2&sort=media.metadata.title")
        #expect(try AbsRequest.file(account, id: "li_1", ino: "11").url?.absoluteString
            == "https://abs.example.test/api/items/li_1/file/11/download")
        #expect(try AbsRequest.item(account, id: "a/b").url?.absoluteString
            == "https://abs.example.test/api/items/a%2Fb?expanded=1")
    }

    @Test func theAccountPrintsNoToken() {
        for text in [account.description, account.debugDescription, "\(account)", String(reflecting: account)] {
            #expect(!text.contains("SECRET-TOKEN-VALUE"))
        }
    }

    @Test func anIdThatNamesADirectoryIsRefused() {
        for id in ["", ".", ".."] {
            #expect(throws: AbsError.badId) { try AbsRequest.item(account, id: id) }
            #expect(throws: AbsError.badId) { try AbsRequest.file(account, id: "li_1", ino: id) }
        }
    }

    @Test func loginPostsTheUserAndPasswordAsJSONAndSendsNoToken() throws {
        let request = AbsRequest.login(address: account.address, user: "ann", password: "p\"w")

        #expect(request.httpMethod == "POST")
        #expect(request.url?.absoluteString == "https://abs.example.test/login")
        #expect(request.value(forHTTPHeaderField: "Authorization") == nil)
        let body = try #require(request.httpBody)
        let json = try #require(try JSONSerialization.jsonObject(with: body) as? [String: String])
        #expect(json == ["username": "ann", "password": "p\"w"])
    }
}
