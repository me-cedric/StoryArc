import Foundation
import Testing

@testable import Kosync

/// The requests a kosync server is sent and how its answers are read.
///
/// Mirrors Android's `KosyncRequestTest`, case for case.
@Suite("KOReader sync requests")
struct KosyncRequestTests {

    private let account = KosyncAccount(
        address: URL(string: "https://sync.example.com/base")!, user: "ann",
        key: "5ebe2294ecd0e0f08eab7690d2a6ee69", deviceID: "dev1"
    )

    @Test("The key is the MD5 of the password, in lowercase hex")
    func key() {
        #expect(KosyncAccount.key(forPassword: "secret") == "5ebe2294ecd0e0f08eab7690d2a6ee69")
    }

    @Test("Every request carries the KOReader headers")
    func headers() {
        let request = KosyncRequest.authorize(account)
        #expect(request.url?.absoluteString == "https://sync.example.com/base/users/auth")
        #expect(request.httpMethod == "GET")
        #expect(request.value(forHTTPHeaderField: "Accept") == "application/vnd.koreader.v1+json")
        #expect(request.value(forHTTPHeaderField: "x-auth-user") == "ann")
        #expect(request.value(forHTTPHeaderField: "x-auth-key") == account.key)
    }

    @Test("A pull names the document in the path")
    func pull() {
        let request = KosyncRequest.progress(of: "abc", account)
        #expect(request.url?.absoluteString == "https://sync.example.com/base/syncs/progress/abc")
        #expect(request.httpMethod == "GET")
    }

    @Test("A push is a PUT with the five fields KOReader requires")
    func push() throws {
        let request = KosyncRequest.push(document: "abc", progress: "5", percentage: 0.4, account, device: "StoryArc")
        #expect(request.httpMethod == "PUT")
        #expect(request.value(forHTTPHeaderField: "Content-Type") == "application/json")
        let body = try #require(request.httpBody)
        let json = try #require(try JSONSerialization.jsonObject(with: body) as? [String: Any])
        #expect(json["document"] as? String == "abc")
        #expect(json["progress"] as? String == "5")
        #expect(json["percentage"] as? Double == 0.4)
        #expect(json["device"] as? String == "StoryArc")
        #expect(json["device_id"] as? String == "dev1")
    }

    @Test("An answer with a percentage is a record")
    func parse() {
        let body = Data(#"{"document":"abc","progress":"7","percentage":0.5,"device":"Kindle","device_id":"k"}"#.utf8)
        #expect(KosyncRemote.parse(body) == KosyncRemote(
            document: "abc", progress: "7", percentage: 0.5, device: "Kindle", deviceID: "k"))
    }

    @Test("An empty answer is no record")
    func parseEmpty() {
        #expect(KosyncRemote.parse(Data("{}".utf8)) == nil)
        #expect(KosyncRemote.parse(Data("nonsense".utf8)) == nil)
    }
}
