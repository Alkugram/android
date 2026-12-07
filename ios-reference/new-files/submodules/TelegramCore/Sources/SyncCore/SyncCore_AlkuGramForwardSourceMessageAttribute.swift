import Foundation
import Postbox

/// AlkuGram: local-only reference from a message we forwarded to the message it was forwarded from.
/// The server does not report the source of forwards out of private chats and groups, so it is
/// recorded when the forward is enqueued and carried over when the server acknowledges the send.
public class AlkuGramForwardSourceMessageAttribute: MessageAttribute {
    public let messageId: MessageId

    public init(messageId: MessageId) {
        self.messageId = messageId
    }

    required public init(decoder: PostboxDecoder) {
        self.messageId = MessageId(peerId: PeerId(decoder.decodeInt64ForKey("p", orElse: 0)), namespace: decoder.decodeInt32ForKey("n", orElse: 0), id: decoder.decodeInt32ForKey("i", orElse: 0))
    }

    public func encode(_ encoder: PostboxEncoder) {
        encoder.encodeInt64(self.messageId.peerId.toInt64(), forKey: "p")
        encoder.encodeInt32(self.messageId.namespace, forKey: "n")
        encoder.encodeInt32(self.messageId.id, forKey: "i")
    }
}
