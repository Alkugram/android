public extension Api {
    enum ButtonType: TypeConstructorDescription {
        public class Cons_buttonTypeRequestPeer: TypeConstructorDescription {
            public var flags: Int32
            public var buttonId: Int32
            public var peerType: Api.RequestPeerType
            public var maxQuantity: Int32
            public init(flags: Int32, buttonId: Int32, peerType: Api.RequestPeerType, maxQuantity: Int32) {
                self.flags = flags
                self.buttonId = buttonId
                self.peerType = peerType
                self.maxQuantity = maxQuantity
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("buttonTypeRequestPeer", [("flags", ConstructorParameterDescription(self.flags)), ("buttonId", ConstructorParameterDescription(self.buttonId)), ("peerType", ConstructorParameterDescription(self.peerType)), ("maxQuantity", ConstructorParameterDescription(self.maxQuantity))])
            }
        }
        public class Cons_buttonTypeRequestPoll: TypeConstructorDescription {
            public var flags: Int32
            public var quiz: Api.Bool?
            public init(flags: Int32, quiz: Api.Bool?) {
                self.flags = flags
                self.quiz = quiz
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("buttonTypeRequestPoll", [("flags", ConstructorParameterDescription(self.flags)), ("quiz", ConstructorParameterDescription(self.quiz))])
            }
        }
        public class Cons_buttonTypeSimpleWebView: TypeConstructorDescription {
            public var url: String
            public init(url: String) {
                self.url = url
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("buttonTypeSimpleWebView", [("url", ConstructorParameterDescription(self.url))])
            }
        }
        public class Cons_inputButtonTypeRequestPeer: TypeConstructorDescription {
            public var flags: Int32
            public var buttonId: Int32
            public var peerType: Api.RequestPeerType
            public var maxQuantity: Int32
            public init(flags: Int32, buttonId: Int32, peerType: Api.RequestPeerType, maxQuantity: Int32) {
                self.flags = flags
                self.buttonId = buttonId
                self.peerType = peerType
                self.maxQuantity = maxQuantity
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inputButtonTypeRequestPeer", [("flags", ConstructorParameterDescription(self.flags)), ("buttonId", ConstructorParameterDescription(self.buttonId)), ("peerType", ConstructorParameterDescription(self.peerType)), ("maxQuantity", ConstructorParameterDescription(self.maxQuantity))])
            }
        }
        case buttonTypeDefault
        case buttonTypeRequestGeoLocation
        case buttonTypeRequestPeer(Cons_buttonTypeRequestPeer)
        case buttonTypeRequestPhone
        case buttonTypeRequestPoll(Cons_buttonTypeRequestPoll)
        case buttonTypeSimpleWebView(Cons_buttonTypeSimpleWebView)
        case inputButtonTypeRequestPeer(Cons_inputButtonTypeRequestPeer)

        public func serialize(_ buffer: Buffer, _ boxed: Swift.Bool) {
            switch self {
            case .buttonTypeDefault:
                if boxed {
                    buffer.appendInt32(-908226327)
                }
                break
            case .buttonTypeRequestGeoLocation:
                if boxed {
                    buffer.appendInt32(-1678843584)
                }
                break
            case .buttonTypeRequestPeer(let _data):
                if boxed {
                    buffer.appendInt32(1331208759)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                serializeInt32(_data.buttonId, buffer: buffer, boxed: false)
                _data.peerType.serialize(buffer, true)
                serializeInt32(_data.maxQuantity, buffer: buffer, boxed: false)
                break
            case .buttonTypeRequestPhone:
                if boxed {
                    buffer.appendInt32(-549636359)
                }
                break
            case .buttonTypeRequestPoll(let _data):
                if boxed {
                    buffer.appendInt32(-1429209212)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                if Int(_data.flags) & Int(1 << 0) != 0 {
                    _data.quiz!.serialize(buffer, true)
                }
                break
            case .buttonTypeSimpleWebView(let _data):
                if boxed {
                    buffer.appendInt32(-1072014982)
                }
                serializeString(_data.url, buffer: buffer, boxed: false)
                break
            case .inputButtonTypeRequestPeer(let _data):
                if boxed {
                    buffer.appendInt32(1071802622)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                serializeInt32(_data.buttonId, buffer: buffer, boxed: false)
                _data.peerType.serialize(buffer, true)
                serializeInt32(_data.maxQuantity, buffer: buffer, boxed: false)
                break
            }
        }

        public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
            switch self {
            case .buttonTypeDefault:
                return ("buttonTypeDefault", [])
            case .buttonTypeRequestGeoLocation:
                return ("buttonTypeRequestGeoLocation", [])
            case .buttonTypeRequestPeer(let _data):
                return ("buttonTypeRequestPeer", [("flags", ConstructorParameterDescription(_data.flags)), ("buttonId", ConstructorParameterDescription(_data.buttonId)), ("peerType", ConstructorParameterDescription(_data.peerType)), ("maxQuantity", ConstructorParameterDescription(_data.maxQuantity))])
            case .buttonTypeRequestPhone:
                return ("buttonTypeRequestPhone", [])
            case .buttonTypeRequestPoll(let _data):
                return ("buttonTypeRequestPoll", [("flags", ConstructorParameterDescription(_data.flags)), ("quiz", ConstructorParameterDescription(_data.quiz))])
            case .buttonTypeSimpleWebView(let _data):
                return ("buttonTypeSimpleWebView", [("url", ConstructorParameterDescription(_data.url))])
            case .inputButtonTypeRequestPeer(let _data):
                return ("inputButtonTypeRequestPeer", [("flags", ConstructorParameterDescription(_data.flags)), ("buttonId", ConstructorParameterDescription(_data.buttonId)), ("peerType", ConstructorParameterDescription(_data.peerType)), ("maxQuantity", ConstructorParameterDescription(_data.maxQuantity))])
            }
        }

        public static func parse_buttonTypeDefault(_ reader: BufferReader) -> ButtonType? {
            return Api.ButtonType.buttonTypeDefault
        }
        public static func parse_buttonTypeRequestGeoLocation(_ reader: BufferReader) -> ButtonType? {
            return Api.ButtonType.buttonTypeRequestGeoLocation
        }
        public static func parse_buttonTypeRequestPeer(_ reader: BufferReader) -> ButtonType? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: Int32?
            _2 = reader.readInt32()
            var _3: Api.RequestPeerType?
            if let signature = reader.readInt32() {
                _3 = Api.parse(reader, signature: signature) as? Api.RequestPeerType
            }
            var _4: Int32?
            _4 = reader.readInt32()
            let _c1 = _1 != nil
            let _c2 = _2 != nil
            let _c3 = _3 != nil
            let _c4 = _4 != nil
            if _c1 && _c2 && _c3 && _c4 {
                return Api.ButtonType.buttonTypeRequestPeer(Cons_buttonTypeRequestPeer(flags: _1!, buttonId: _2!, peerType: _3!, maxQuantity: _4!))
            }
            else {
                return nil
            }
        }
        public static func parse_buttonTypeRequestPhone(_ reader: BufferReader) -> ButtonType? {
            return Api.ButtonType.buttonTypeRequestPhone
        }
        public static func parse_buttonTypeRequestPoll(_ reader: BufferReader) -> ButtonType? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: Api.Bool?
            if Int(_1 ?? 0) & Int(1 << 0) != 0 {
                if let signature = reader.readInt32() {
                    _2 = Api.parse(reader, signature: signature) as? Api.Bool
                }
            }
            let _c1 = _1 != nil
            let _c2 = (Int(_1 ?? 0) & Int(1 << 0) == 0) || _2 != nil
            if _c1 && _c2 {
                return Api.ButtonType.buttonTypeRequestPoll(Cons_buttonTypeRequestPoll(flags: _1!, quiz: _2))
            }
            else {
                return nil
            }
        }
        public static func parse_buttonTypeSimpleWebView(_ reader: BufferReader) -> ButtonType? {
            var _1: String?
            _1 = parseString(reader)
            let _c1 = _1 != nil
            if _c1 {
                return Api.ButtonType.buttonTypeSimpleWebView(Cons_buttonTypeSimpleWebView(url: _1!))
            }
            else {
                return nil
            }
        }
        public static func parse_inputButtonTypeRequestPeer(_ reader: BufferReader) -> ButtonType? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: Int32?
            _2 = reader.readInt32()
            var _3: Api.RequestPeerType?
            if let signature = reader.readInt32() {
                _3 = Api.parse(reader, signature: signature) as? Api.RequestPeerType
            }
            var _4: Int32?
            _4 = reader.readInt32()
            let _c1 = _1 != nil
            let _c2 = _2 != nil
            let _c3 = _3 != nil
            let _c4 = _4 != nil
            if _c1 && _c2 && _c3 && _c4 {
                return Api.ButtonType.inputButtonTypeRequestPeer(Cons_inputButtonTypeRequestPeer(flags: _1!, buttonId: _2!, peerType: _3!, maxQuantity: _4!))
            }
            else {
                return nil
            }
        }
    }
}
public extension Api {
    indirect enum InlineButtonType: TypeConstructorDescription {
        public class Cons_inlineButtonTypeCallback: TypeConstructorDescription {
            public var flags: Int32
            public var data: Buffer
            public init(flags: Int32, data: Buffer) {
                self.flags = flags
                self.data = data
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inlineButtonTypeCallback", [("flags", ConstructorParameterDescription(self.flags)), ("data", ConstructorParameterDescription(self.data))])
            }
        }
        public class Cons_inlineButtonTypeCopy: TypeConstructorDescription {
            public var copyText: String
            public init(copyText: String) {
                self.copyText = copyText
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inlineButtonTypeCopy", [("copyText", ConstructorParameterDescription(self.copyText))])
            }
        }
        public class Cons_inlineButtonTypeSwitchInline: TypeConstructorDescription {
            public var flags: Int32
            public var query: String
            public var peerTypes: [Api.InlineQueryPeerType]?
            public init(flags: Int32, query: String, peerTypes: [Api.InlineQueryPeerType]?) {
                self.flags = flags
                self.query = query
                self.peerTypes = peerTypes
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inlineButtonTypeSwitchInline", [("flags", ConstructorParameterDescription(self.flags)), ("query", ConstructorParameterDescription(self.query)), ("peerTypes", ConstructorParameterDescription(self.peerTypes))])
            }
        }
        public class Cons_inlineButtonTypeUrl: TypeConstructorDescription {
            public var url: String
            public init(url: String) {
                self.url = url
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inlineButtonTypeUrl", [("url", ConstructorParameterDescription(self.url))])
            }
        }
        public class Cons_inlineButtonTypeUrlAuth: TypeConstructorDescription {
            public var flags: Int32
            public var fwdText: String?
            public var url: String
            public var buttonId: Int32
            public init(flags: Int32, fwdText: String?, url: String, buttonId: Int32) {
                self.flags = flags
                self.fwdText = fwdText
                self.url = url
                self.buttonId = buttonId
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inlineButtonTypeUrlAuth", [("flags", ConstructorParameterDescription(self.flags)), ("fwdText", ConstructorParameterDescription(self.fwdText)), ("url", ConstructorParameterDescription(self.url)), ("buttonId", ConstructorParameterDescription(self.buttonId))])
            }
        }
        public class Cons_inlineButtonTypeUserProfile: TypeConstructorDescription {
            public var userId: Int64
            public init(userId: Int64) {
                self.userId = userId
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inlineButtonTypeUserProfile", [("userId", ConstructorParameterDescription(self.userId))])
            }
        }
        public class Cons_inlineButtonTypeWebView: TypeConstructorDescription {
            public var url: String
            public init(url: String) {
                self.url = url
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inlineButtonTypeWebView", [("url", ConstructorParameterDescription(self.url))])
            }
        }
        public class Cons_inputInlineButtonTypeUrlAuth: TypeConstructorDescription {
            public var flags: Int32
            public var fwdText: String?
            public var url: String
            public var bot: Api.InputUser?
            public init(flags: Int32, fwdText: String?, url: String, bot: Api.InputUser?) {
                self.flags = flags
                self.fwdText = fwdText
                self.url = url
                self.bot = bot
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inputInlineButtonTypeUrlAuth", [("flags", ConstructorParameterDescription(self.flags)), ("fwdText", ConstructorParameterDescription(self.fwdText)), ("url", ConstructorParameterDescription(self.url)), ("bot", ConstructorParameterDescription(self.bot))])
            }
        }
        public class Cons_inputInlineButtonTypeUserProfile: TypeConstructorDescription {
            public var userId: Api.InputUser
            public init(userId: Api.InputUser) {
                self.userId = userId
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("inputInlineButtonTypeUserProfile", [("userId", ConstructorParameterDescription(self.userId))])
            }
        }
        case inlineButtonTypeBuy
        case inlineButtonTypeCallback(Cons_inlineButtonTypeCallback)
        case inlineButtonTypeCopy(Cons_inlineButtonTypeCopy)
        case inlineButtonTypeDisabled
        case inlineButtonTypeGame
        case inlineButtonTypeSwitchInline(Cons_inlineButtonTypeSwitchInline)
        case inlineButtonTypeUrl(Cons_inlineButtonTypeUrl)
        case inlineButtonTypeUrlAuth(Cons_inlineButtonTypeUrlAuth)
        case inlineButtonTypeUserProfile(Cons_inlineButtonTypeUserProfile)
        case inlineButtonTypeWebView(Cons_inlineButtonTypeWebView)
        case inputInlineButtonTypeUrlAuth(Cons_inputInlineButtonTypeUrlAuth)
        case inputInlineButtonTypeUserProfile(Cons_inputInlineButtonTypeUserProfile)

        public func serialize(_ buffer: Buffer, _ boxed: Swift.Bool) {
            switch self {
            case .inlineButtonTypeBuy:
                if boxed {
                    buffer.appendInt32(1220204453)
                }
                break
            case .inlineButtonTypeCallback(let _data):
                if boxed {
                    buffer.appendInt32(693484600)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                serializeBytes(_data.data, buffer: buffer, boxed: false)
                break
            case .inlineButtonTypeCopy(let _data):
                if boxed {
                    buffer.appendInt32(-1273154958)
                }
                serializeString(_data.copyText, buffer: buffer, boxed: false)
                break
            case .inlineButtonTypeDisabled:
                if boxed {
                    buffer.appendInt32(-1539808867)
                }
                break
            case .inlineButtonTypeGame:
                if boxed {
                    buffer.appendInt32(1557360797)
                }
                break
            case .inlineButtonTypeSwitchInline(let _data):
                if boxed {
                    buffer.appendInt32(-1820901387)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                serializeString(_data.query, buffer: buffer, boxed: false)
                if Int(_data.flags) & Int(1 << 1) != 0 {
                    buffer.appendInt32(481674261)
                    buffer.appendInt32(Int32(_data.peerTypes!.count))
                    for item in _data.peerTypes! {
                        item.serialize(buffer, true)
                    }
                }
                break
            case .inlineButtonTypeUrl(let _data):
                if boxed {
                    buffer.appendInt32(-324732716)
                }
                serializeString(_data.url, buffer: buffer, boxed: false)
                break
            case .inlineButtonTypeUrlAuth(let _data):
                if boxed {
                    buffer.appendInt32(-1076875870)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                if Int(_data.flags) & Int(1 << 0) != 0 {
                    serializeString(_data.fwdText!, buffer: buffer, boxed: false)
                }
                serializeString(_data.url, buffer: buffer, boxed: false)
                serializeInt32(_data.buttonId, buffer: buffer, boxed: false)
                break
            case .inlineButtonTypeUserProfile(let _data):
                if boxed {
                    buffer.appendInt32(1067663311)
                }
                serializeInt64(_data.userId, buffer: buffer, boxed: false)
                break
            case .inlineButtonTypeWebView(let _data):
                if boxed {
                    buffer.appendInt32(1003140532)
                }
                serializeString(_data.url, buffer: buffer, boxed: false)
                break
            case .inputInlineButtonTypeUrlAuth(let _data):
                if boxed {
                    buffer.appendInt32(-1721647948)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                if Int(_data.flags) & Int(1 << 1) != 0 {
                    serializeString(_data.fwdText!, buffer: buffer, boxed: false)
                }
                serializeString(_data.url, buffer: buffer, boxed: false)
                if Int(_data.flags) & Int(1 << 2) != 0 {
                    _data.bot!.serialize(buffer, true)
                }
                break
            case .inputInlineButtonTypeUserProfile(let _data):
                if boxed {
                    buffer.appendInt32(1408487002)
                }
                _data.userId.serialize(buffer, true)
                break
            }
        }

        public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
            switch self {
            case .inlineButtonTypeBuy:
                return ("inlineButtonTypeBuy", [])
            case .inlineButtonTypeCallback(let _data):
                return ("inlineButtonTypeCallback", [("flags", ConstructorParameterDescription(_data.flags)), ("data", ConstructorParameterDescription(_data.data))])
            case .inlineButtonTypeCopy(let _data):
                return ("inlineButtonTypeCopy", [("copyText", ConstructorParameterDescription(_data.copyText))])
            case .inlineButtonTypeDisabled:
                return ("inlineButtonTypeDisabled", [])
            case .inlineButtonTypeGame:
                return ("inlineButtonTypeGame", [])
            case .inlineButtonTypeSwitchInline(let _data):
                return ("inlineButtonTypeSwitchInline", [("flags", ConstructorParameterDescription(_data.flags)), ("query", ConstructorParameterDescription(_data.query)), ("peerTypes", ConstructorParameterDescription(_data.peerTypes))])
            case .inlineButtonTypeUrl(let _data):
                return ("inlineButtonTypeUrl", [("url", ConstructorParameterDescription(_data.url))])
            case .inlineButtonTypeUrlAuth(let _data):
                return ("inlineButtonTypeUrlAuth", [("flags", ConstructorParameterDescription(_data.flags)), ("fwdText", ConstructorParameterDescription(_data.fwdText)), ("url", ConstructorParameterDescription(_data.url)), ("buttonId", ConstructorParameterDescription(_data.buttonId))])
            case .inlineButtonTypeUserProfile(let _data):
                return ("inlineButtonTypeUserProfile", [("userId", ConstructorParameterDescription(_data.userId))])
            case .inlineButtonTypeWebView(let _data):
                return ("inlineButtonTypeWebView", [("url", ConstructorParameterDescription(_data.url))])
            case .inputInlineButtonTypeUrlAuth(let _data):
                return ("inputInlineButtonTypeUrlAuth", [("flags", ConstructorParameterDescription(_data.flags)), ("fwdText", ConstructorParameterDescription(_data.fwdText)), ("url", ConstructorParameterDescription(_data.url)), ("bot", ConstructorParameterDescription(_data.bot))])
            case .inputInlineButtonTypeUserProfile(let _data):
                return ("inputInlineButtonTypeUserProfile", [("userId", ConstructorParameterDescription(_data.userId))])
            }
        }

        public static func parse_inlineButtonTypeBuy(_ reader: BufferReader) -> InlineButtonType? {
            return Api.InlineButtonType.inlineButtonTypeBuy
        }
        public static func parse_inlineButtonTypeCallback(_ reader: BufferReader) -> InlineButtonType? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: Buffer?
            _2 = parseBytes(reader)
            let _c1 = _1 != nil
            let _c2 = _2 != nil
            if _c1 && _c2 {
                return Api.InlineButtonType.inlineButtonTypeCallback(Cons_inlineButtonTypeCallback(flags: _1!, data: _2!))
            }
            else {
                return nil
            }
        }
        public static func parse_inlineButtonTypeCopy(_ reader: BufferReader) -> InlineButtonType? {
            var _1: String?
            _1 = parseString(reader)
            let _c1 = _1 != nil
            if _c1 {
                return Api.InlineButtonType.inlineButtonTypeCopy(Cons_inlineButtonTypeCopy(copyText: _1!))
            }
            else {
                return nil
            }
        }
        public static func parse_inlineButtonTypeDisabled(_ reader: BufferReader) -> InlineButtonType? {
            return Api.InlineButtonType.inlineButtonTypeDisabled
        }
        public static func parse_inlineButtonTypeGame(_ reader: BufferReader) -> InlineButtonType? {
            return Api.InlineButtonType.inlineButtonTypeGame
        }
        public static func parse_inlineButtonTypeSwitchInline(_ reader: BufferReader) -> InlineButtonType? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: String?
            _2 = parseString(reader)
            var _3: [Api.InlineQueryPeerType]?
            if Int(_1 ?? 0) & Int(1 << 1) != 0 {
                if let _ = reader.readInt32() {
                    _3 = Api.parseVector(reader, elementSignature: 0, elementType: Api.InlineQueryPeerType.self)
                }
            }
            let _c1 = _1 != nil
            let _c2 = _2 != nil
            let _c3 = (Int(_1 ?? 0) & Int(1 << 1) == 0) || _3 != nil
            if _c1 && _c2 && _c3 {
                return Api.InlineButtonType.inlineButtonTypeSwitchInline(Cons_inlineButtonTypeSwitchInline(flags: _1!, query: _2!, peerTypes: _3))
            }
            else {
                return nil
            }
        }
        public static func parse_inlineButtonTypeUrl(_ reader: BufferReader) -> InlineButtonType? {
            var _1: String?
            _1 = parseString(reader)
            let _c1 = _1 != nil
            if _c1 {
                return Api.InlineButtonType.inlineButtonTypeUrl(Cons_inlineButtonTypeUrl(url: _1!))
            }
            else {
                return nil
            }
        }
        public static func parse_inlineButtonTypeUrlAuth(_ reader: BufferReader) -> InlineButtonType? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: String?
            if Int(_1 ?? 0) & Int(1 << 0) != 0 {
                _2 = parseString(reader)
            }
            var _3: String?
            _3 = parseString(reader)
            var _4: Int32?
            _4 = reader.readInt32()
            let _c1 = _1 != nil
            let _c2 = (Int(_1 ?? 0) & Int(1 << 0) == 0) || _2 != nil
            let _c3 = _3 != nil
            let _c4 = _4 != nil
            if _c1 && _c2 && _c3 && _c4 {
                return Api.InlineButtonType.inlineButtonTypeUrlAuth(Cons_inlineButtonTypeUrlAuth(flags: _1!, fwdText: _2, url: _3!, buttonId: _4!))
            }
            else {
                return nil
            }
        }
        public static func parse_inlineButtonTypeUserProfile(_ reader: BufferReader) -> InlineButtonType? {
            var _1: Int64?
            _1 = reader.readInt64()
            let _c1 = _1 != nil
            if _c1 {
                return Api.InlineButtonType.inlineButtonTypeUserProfile(Cons_inlineButtonTypeUserProfile(userId: _1!))
            }
            else {
                return nil
            }
        }
        public static func parse_inlineButtonTypeWebView(_ reader: BufferReader) -> InlineButtonType? {
            var _1: String?
            _1 = parseString(reader)
            let _c1 = _1 != nil
            if _c1 {
                return Api.InlineButtonType.inlineButtonTypeWebView(Cons_inlineButtonTypeWebView(url: _1!))
            }
            else {
                return nil
            }
        }
        public static func parse_inputInlineButtonTypeUrlAuth(_ reader: BufferReader) -> InlineButtonType? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: String?
            if Int(_1 ?? 0) & Int(1 << 1) != 0 {
                _2 = parseString(reader)
            }
            var _3: String?
            _3 = parseString(reader)
            var _4: Api.InputUser?
            if Int(_1 ?? 0) & Int(1 << 2) != 0 {
                if let signature = reader.readInt32() {
                    _4 = Api.parse(reader, signature: signature) as? Api.InputUser
                }
            }
            let _c1 = _1 != nil
            let _c2 = (Int(_1 ?? 0) & Int(1 << 1) == 0) || _2 != nil
            let _c3 = _3 != nil
            let _c4 = (Int(_1 ?? 0) & Int(1 << 2) == 0) || _4 != nil
            if _c1 && _c2 && _c3 && _c4 {
                return Api.InlineButtonType.inputInlineButtonTypeUrlAuth(Cons_inputInlineButtonTypeUrlAuth(flags: _1!, fwdText: _2, url: _3!, bot: _4))
            }
            else {
                return nil
            }
        }
        public static func parse_inputInlineButtonTypeUserProfile(_ reader: BufferReader) -> InlineButtonType? {
            var _1: Api.InputUser?
            if let signature = reader.readInt32() {
                _1 = Api.parse(reader, signature: signature) as? Api.InputUser
            }
            let _c1 = _1 != nil
            if _c1 {
                return Api.InlineButtonType.inputInlineButtonTypeUserProfile(Cons_inputInlineButtonTypeUserProfile(userId: _1!))
            }
            else {
                return nil
            }
        }
    }
}
public extension Api {
    indirect enum KeyboardInlineButton: TypeConstructorDescription {
        public class Cons_keyboardInlineButton: TypeConstructorDescription {
            public var flags: Int32
            public var style: Api.KeyboardButtonStyle?
            public var text: String
            public var type: Api.InlineButtonType
            public init(flags: Int32, style: Api.KeyboardButtonStyle?, text: String, type: Api.InlineButtonType) {
                self.flags = flags
                self.style = style
                self.text = text
                self.type = type
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("keyboardInlineButton", [("flags", ConstructorParameterDescription(self.flags)), ("style", ConstructorParameterDescription(self.style)), ("text", ConstructorParameterDescription(self.text)), ("type", ConstructorParameterDescription(self.type))])
            }
        }
        case keyboardInlineButton(Cons_keyboardInlineButton)

        public func serialize(_ buffer: Buffer, _ boxed: Swift.Bool) {
            switch self {
            case .keyboardInlineButton(let _data):
                if boxed {
                    buffer.appendInt32(297902882)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                if Int(_data.flags) & Int(1 << 10) != 0 {
                    _data.style!.serialize(buffer, true)
                }
                serializeString(_data.text, buffer: buffer, boxed: false)
                _data.type.serialize(buffer, true)
                break
            }
        }

        public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
            switch self {
            case .keyboardInlineButton(let _data):
                return ("keyboardInlineButton", [("flags", ConstructorParameterDescription(_data.flags)), ("style", ConstructorParameterDescription(_data.style)), ("text", ConstructorParameterDescription(_data.text)), ("type", ConstructorParameterDescription(_data.type))])
            }
        }

        public static func parse_keyboardInlineButton(_ reader: BufferReader) -> KeyboardInlineButton? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: Api.KeyboardButtonStyle?
            if Int(_1 ?? 0) & Int(1 << 10) != 0 {
                if let signature = reader.readInt32() {
                    _2 = Api.parse(reader, signature: signature) as? Api.KeyboardButtonStyle
                }
            }
            var _3: String?
            _3 = parseString(reader)
            var _4: Api.InlineButtonType?
            if let signature = reader.readInt32() {
                _4 = Api.parse(reader, signature: signature) as? Api.InlineButtonType
            }
            let _c1 = _1 != nil
            let _c2 = (Int(_1 ?? 0) & Int(1 << 10) == 0) || _2 != nil
            let _c3 = _3 != nil
            let _c4 = _4 != nil
            if _c1 && _c2 && _c3 && _c4 {
                return Api.KeyboardInlineButton.keyboardInlineButton(Cons_keyboardInlineButton(flags: _1!, style: _2, text: _3!, type: _4!))
            }
            else {
                return nil
            }
        }
    }
}
public extension Api {
    enum KeyboardInlineButtonRow: TypeConstructorDescription {
        public class Cons_keyboardInlineButtonRow: TypeConstructorDescription {
            public var buttons: [Api.KeyboardInlineButton]
            public init(buttons: [Api.KeyboardInlineButton]) {
                self.buttons = buttons
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("keyboardInlineButtonRow", [("buttons", ConstructorParameterDescription(self.buttons))])
            }
        }
        case keyboardInlineButtonRow(Cons_keyboardInlineButtonRow)

        public func serialize(_ buffer: Buffer, _ boxed: Swift.Bool) {
            switch self {
            case .keyboardInlineButtonRow(let _data):
                if boxed {
                    buffer.appendInt32(423758582)
                }
                buffer.appendInt32(481674261)
                buffer.appendInt32(Int32(_data.buttons.count))
                for item in _data.buttons {
                    item.serialize(buffer, true)
                }
                break
            }
        }

        public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
            switch self {
            case .keyboardInlineButtonRow(let _data):
                return ("keyboardInlineButtonRow", [("buttons", ConstructorParameterDescription(_data.buttons))])
            }
        }

        public static func parse_keyboardInlineButtonRow(_ reader: BufferReader) -> KeyboardInlineButtonRow? {
            var _1: [Api.KeyboardInlineButton]?
            if let _ = reader.readInt32() {
                _1 = Api.parseVector(reader, elementSignature: 0, elementType: Api.KeyboardInlineButton.self)
            }
            let _c1 = _1 != nil
            if _c1 {
                return Api.KeyboardInlineButtonRow.keyboardInlineButtonRow(Cons_keyboardInlineButtonRow(buttons: _1!))
            }
            else {
                return nil
            }
        }
    }
}
public extension Api {
    indirect enum PageButton: TypeConstructorDescription {
        public class Cons_pageButton: TypeConstructorDescription {
            public var flags: Int32
            public var text: Api.RichText
            public var type: Api.InlineButtonType
            public var style: Api.RichButtonStyle?
            public init(flags: Int32, text: Api.RichText, type: Api.InlineButtonType, style: Api.RichButtonStyle?) {
                self.flags = flags
                self.text = text
                self.type = type
                self.style = style
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("pageButton", [("flags", ConstructorParameterDescription(self.flags)), ("text", ConstructorParameterDescription(self.text)), ("type", ConstructorParameterDescription(self.type)), ("style", ConstructorParameterDescription(self.style))])
            }
        }
        case pageButton(Cons_pageButton)

        public func serialize(_ buffer: Buffer, _ boxed: Swift.Bool) {
            switch self {
            case .pageButton(let _data):
                if boxed {
                    buffer.appendInt32(1764381832)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                _data.text.serialize(buffer, true)
                _data.type.serialize(buffer, true)
                if Int(_data.flags) & Int(1 << 0) != 0 {
                    _data.style!.serialize(buffer, true)
                }
                break
            }
        }

        public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
            switch self {
            case .pageButton(let _data):
                return ("pageButton", [("flags", ConstructorParameterDescription(_data.flags)), ("text", ConstructorParameterDescription(_data.text)), ("type", ConstructorParameterDescription(_data.type)), ("style", ConstructorParameterDescription(_data.style))])
            }
        }

        public static func parse_pageButton(_ reader: BufferReader) -> PageButton? {
            var _1: Int32?
            _1 = reader.readInt32()
            var _2: Api.RichText?
            if let signature = reader.readInt32() {
                _2 = Api.parse(reader, signature: signature) as? Api.RichText
            }
            var _3: Api.InlineButtonType?
            if let signature = reader.readInt32() {
                _3 = Api.parse(reader, signature: signature) as? Api.InlineButtonType
            }
            var _4: Api.RichButtonStyle?
            if Int(_1 ?? 0) & Int(1 << 0) != 0 {
                if let signature = reader.readInt32() {
                    _4 = Api.parse(reader, signature: signature) as? Api.RichButtonStyle
                }
            }
            let _c1 = _1 != nil
            let _c2 = _2 != nil
            let _c3 = _3 != nil
            let _c4 = (Int(_1 ?? 0) & Int(1 << 0) == 0) || _4 != nil
            if _c1 && _c2 && _c3 && _c4 {
                return Api.PageButton.pageButton(Cons_pageButton(flags: _1!, text: _2!, type: _3!, style: _4))
            }
            else {
                return nil
            }
        }
    }
}
public extension Api {
    enum RichButtonStyle: TypeConstructorDescription {
        public class Cons_richButtonStyle: TypeConstructorDescription {
            public var flags: Int32
            public init(flags: Int32) {
                self.flags = flags
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("richButtonStyle", [("flags", ConstructorParameterDescription(self.flags))])
            }
        }
        case richButtonStyle(Cons_richButtonStyle)

        public func serialize(_ buffer: Buffer, _ boxed: Swift.Bool) {
            switch self {
            case .richButtonStyle(let _data):
                if boxed {
                    buffer.appendInt32(63312061)
                }
                serializeInt32(_data.flags, buffer: buffer, boxed: false)
                break
            }
        }

        public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
            switch self {
            case .richButtonStyle(let _data):
                return ("richButtonStyle", [("flags", ConstructorParameterDescription(_data.flags))])
            }
        }

        public static func parse_richButtonStyle(_ reader: BufferReader) -> RichButtonStyle? {
            var _1: Int32?
            _1 = reader.readInt32()
            let _c1 = _1 != nil
            if _c1 {
                return Api.RichButtonStyle.richButtonStyle(Cons_richButtonStyle(flags: _1!))
            }
            else {
                return nil
            }
        }
    }
}
public extension Api.auth {
    enum FirebasePnvIntent: TypeConstructorDescription {
        public class Cons_firebasePnvIntent: TypeConstructorDescription {
            public var nonce: String
            public var digitalCredentialPayload: String
            public init(nonce: String, digitalCredentialPayload: String) {
                self.nonce = nonce
                self.digitalCredentialPayload = digitalCredentialPayload
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("firebasePnvIntent", [("nonce", ConstructorParameterDescription(self.nonce)), ("digitalCredentialPayload", ConstructorParameterDescription(self.digitalCredentialPayload))])
            }
        }
        case firebasePnvIntent(Cons_firebasePnvIntent)

        public func serialize(_ buffer: Buffer, _ boxed: Swift.Bool) {
            switch self {
            case .firebasePnvIntent(let _data):
                if boxed {
                    buffer.appendInt32(-547700724)
                }
                serializeString(_data.nonce, buffer: buffer, boxed: false)
                serializeString(_data.digitalCredentialPayload, buffer: buffer, boxed: false)
                break
            }
        }

        public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
            switch self {
            case .firebasePnvIntent(let _data):
                return ("firebasePnvIntent", [("nonce", ConstructorParameterDescription(_data.nonce)), ("digitalCredentialPayload", ConstructorParameterDescription(_data.digitalCredentialPayload))])
            }
        }

        public static func parse_firebasePnvIntent(_ reader: BufferReader) -> FirebasePnvIntent? {
            var _1: String?
            _1 = parseString(reader)
            var _2: String?
            _2 = parseString(reader)
            let _c1 = _1 != nil
            let _c2 = _2 != nil
            if _c1 && _c2 {
                return Api.auth.FirebasePnvIntent.firebasePnvIntent(Cons_firebasePnvIntent(nonce: _1!, digitalCredentialPayload: _2!))
            }
            else {
                return nil
            }
        }
    }
}
public extension Api.ephemeral {
    enum WelcomeMessages: TypeConstructorDescription {
        public class Cons_welcomeMessages: TypeConstructorDescription {
            public var hash: Int64
            public var messages: [Api.EphemeralMessage]
            public init(hash: Int64, messages: [Api.EphemeralMessage]) {
                self.hash = hash
                self.messages = messages
            }
            public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
                return ("welcomeMessages", [("hash", ConstructorParameterDescription(self.hash)), ("messages", ConstructorParameterDescription(self.messages))])
            }
        }
        case welcomeMessages(Cons_welcomeMessages)
        case welcomeMessagesNotModified

        public func serialize(_ buffer: Buffer, _ boxed: Swift.Bool) {
            switch self {
            case .welcomeMessages(let _data):
                if boxed {
                    buffer.appendInt32(273664114)
                }
                serializeInt64(_data.hash, buffer: buffer, boxed: false)
                buffer.appendInt32(481674261)
                buffer.appendInt32(Int32(_data.messages.count))
                for item in _data.messages {
                    item.serialize(buffer, true)
                }
                break
            case .welcomeMessagesNotModified:
                if boxed {
                    buffer.appendInt32(1509940017)
                }
                break
            }
        }

        public func descriptionFields() -> (String, [(String, ConstructorParameterDescription)]) {
            switch self {
            case .welcomeMessages(let _data):
                return ("welcomeMessages", [("hash", ConstructorParameterDescription(_data.hash)), ("messages", ConstructorParameterDescription(_data.messages))])
            case .welcomeMessagesNotModified:
                return ("welcomeMessagesNotModified", [])
            }
        }

        public static func parse_welcomeMessages(_ reader: BufferReader) -> WelcomeMessages? {
            var _1: Int64?
            _1 = reader.readInt64()
            var _2: [Api.EphemeralMessage]?
            if let _ = reader.readInt32() {
                _2 = Api.parseVector(reader, elementSignature: 0, elementType: Api.EphemeralMessage.self)
            }
            let _c1 = _1 != nil
            let _c2 = _2 != nil
            if _c1 && _c2 {
                return Api.ephemeral.WelcomeMessages.welcomeMessages(Cons_welcomeMessages(hash: _1!, messages: _2!))
            }
            else {
                return nil
            }
        }
        public static func parse_welcomeMessagesNotModified(_ reader: BufferReader) -> WelcomeMessages? {
            return Api.ephemeral.WelcomeMessages.welcomeMessagesNotModified
        }
    }
}
public extension Api.functions.auth {
    static func finishFirebasePnvLogin(googleToken: String) -> (FunctionDescription, Buffer, DeserializeFunctionResponse<Api.auth.Authorization>) {
        let buffer = Buffer()
        buffer.appendInt32(746916172)
        serializeString(googleToken, buffer: buffer, boxed: false)
        return (FunctionDescription(name: "auth.finishFirebasePnvLogin", parameters: [("googleToken", ConstructorParameterDescription(googleToken))]), buffer, DeserializeFunctionResponse { (buffer: Buffer) -> Api.auth.Authorization? in
            let reader = BufferReader(buffer)
            var result: Api.auth.Authorization?
            if let signature = reader.readInt32() {
                result = Api.parse(reader, signature: signature) as? Api.auth.Authorization
            }
            return result
        })
    }
}
public extension Api.functions.auth {
    static func firebasePnvSignUp(flags: Int32, firstName: String, lastName: String) -> (FunctionDescription, Buffer, DeserializeFunctionResponse<Api.auth.Authorization>) {
        let buffer = Buffer()
        buffer.appendInt32(2017422166)
        serializeInt32(flags, buffer: buffer, boxed: false)
        serializeString(firstName, buffer: buffer, boxed: false)
        serializeString(lastName, buffer: buffer, boxed: false)
        return (FunctionDescription(name: "auth.firebasePnvSignUp", parameters: [("flags", ConstructorParameterDescription(flags)), ("firstName", ConstructorParameterDescription(firstName)), ("lastName", ConstructorParameterDescription(lastName))]), buffer, DeserializeFunctionResponse { (buffer: Buffer) -> Api.auth.Authorization? in
            let reader = BufferReader(buffer)
            var result: Api.auth.Authorization?
            if let signature = reader.readInt32() {
                result = Api.parse(reader, signature: signature) as? Api.auth.Authorization
            }
            return result
        })
    }
}
public extension Api.functions.auth {
    static func initFirebasePnvLogin(apiId: Int32, apiHash: String) -> (FunctionDescription, Buffer, DeserializeFunctionResponse<Api.auth.FirebasePnvIntent>) {
        let buffer = Buffer()
        buffer.appendInt32(2004743034)
        serializeInt32(apiId, buffer: buffer, boxed: false)
        serializeString(apiHash, buffer: buffer, boxed: false)
        return (FunctionDescription(name: "auth.initFirebasePnvLogin", parameters: [("apiId", ConstructorParameterDescription(apiId)), ("apiHash", ConstructorParameterDescription(apiHash))]), buffer, DeserializeFunctionResponse { (buffer: Buffer) -> Api.auth.FirebasePnvIntent? in
            let reader = BufferReader(buffer)
            var result: Api.auth.FirebasePnvIntent?
            if let signature = reader.readInt32() {
                result = Api.parse(reader, signature: signature) as? Api.auth.FirebasePnvIntent
            }
            return result
        })
    }
}
public extension Api.functions.ephemeral {
    static func deleteAllWelcomeMessages(peer: Api.InputPeer) -> (FunctionDescription, Buffer, DeserializeFunctionResponse<Api.Bool>) {
        let buffer = Buffer()
        buffer.appendInt32(1934595873)
        peer.serialize(buffer, true)
        return (FunctionDescription(name: "ephemeral.deleteAllWelcomeMessages", parameters: [("peer", ConstructorParameterDescription(peer))]), buffer, DeserializeFunctionResponse { (buffer: Buffer) -> Api.Bool? in
            let reader = BufferReader(buffer)
            var result: Api.Bool?
            if let signature = reader.readInt32() {
                result = Api.parse(reader, signature: signature) as? Api.Bool
            }
            return result
        })
    }
}
public extension Api.functions.ephemeral {
    static func deleteWelcomeMessage(peer: Api.InputPeer, id: Int32) -> (FunctionDescription, Buffer, DeserializeFunctionResponse<Api.Bool>) {
        let buffer = Buffer()
        buffer.appendInt32(-394090015)
        peer.serialize(buffer, true)
        serializeInt32(id, buffer: buffer, boxed: false)
        return (FunctionDescription(name: "ephemeral.deleteWelcomeMessage", parameters: [("peer", ConstructorParameterDescription(peer)), ("id", ConstructorParameterDescription(id))]), buffer, DeserializeFunctionResponse { (buffer: Buffer) -> Api.Bool? in
            let reader = BufferReader(buffer)
            var result: Api.Bool?
            if let signature = reader.readInt32() {
                result = Api.parse(reader, signature: signature) as? Api.Bool
            }
            return result
        })
    }
}
public extension Api.functions.ephemeral {
    static func editMessage(flags: Int32, peer: Api.InputPeer?, receiverId: Api.InputUser, id: Int32, message: String?, media: Api.InputMedia?, entities: [Api.MessageEntity]?, replyMarkup: Api.ReplyMarkup?, richMessage: Api.InputRichMessage?) -> (FunctionDescription, Buffer, DeserializeFunctionResponse<Api.Updates>) {
        let buffer = Buffer()
        buffer.appendInt32(-811830693)
        serializeInt32(flags, buffer: buffer, boxed: false)
        if Int(flags) & Int(1 << 7) != 0 {
            peer!.serialize(buffer, true)
        }
        receiverId.serialize(buffer, true)
        serializeInt32(id, buffer: buffer, boxed: false)
        if Int(flags) & Int(1 << 0) != 0 {
            serializeString(message!, buffer: buffer, boxed: false)
        }
        if Int(flags) & Int(1 << 3) != 0 {
            media!.serialize(buffer, true)
        }
        if Int(flags) & Int(1 << 1) != 0 {
            buffer.appendInt32(481674261)
            buffer.appendInt32(Int32(entities!.count))
            for item in entities! {
                item.serialize(buffer, true)
            }
        }
        if Int(flags) & Int(1 << 2) != 0 {
            replyMarkup!.serialize(buffer, true)
        }
        if Int(flags) & Int(1 << 4) != 0 {
            richMessage!.serialize(buffer, true)
        }
        return (FunctionDescription(name: "ephemeral.editMessage", parameters: [("flags", ConstructorParameterDescription(flags)), ("peer", ConstructorParameterDescription(peer)), ("receiverId", ConstructorParameterDescription(receiverId)), ("id", ConstructorParameterDescription(id)), ("message", ConstructorParameterDescription(message)), ("media", ConstructorParameterDescription(media)), ("entities", ConstructorParameterDescription(entities)), ("replyMarkup", ConstructorParameterDescription(replyMarkup)), ("richMessage", ConstructorParameterDescription(richMessage))]), buffer, DeserializeFunctionResponse { (buffer: Buffer) -> Api.Updates? in
            let reader = BufferReader(buffer)
            var result: Api.Updates?
            if let signature = reader.readInt32() {
                result = Api.parse(reader, signature: signature) as? Api.Updates
            }
            return result
        })
    }
}
public extension Api.functions.ephemeral {
    static func getWelcomeMessages(peer: Api.InputPeer, hash: Int64) -> (FunctionDescription, Buffer, DeserializeFunctionResponse<Api.ephemeral.WelcomeMessages>) {
        let buffer = Buffer()
        buffer.appendInt32(-610614899)
        peer.serialize(buffer, true)
        serializeInt64(hash, buffer: buffer, boxed: false)
        return (FunctionDescription(name: "ephemeral.getWelcomeMessages", parameters: [("peer", ConstructorParameterDescription(peer)), ("hash", ConstructorParameterDescription(hash))]), buffer, DeserializeFunctionResponse { (buffer: Buffer) -> Api.ephemeral.WelcomeMessages? in
            let reader = BufferReader(buffer)
            var result: Api.ephemeral.WelcomeMessages?
            if let signature = reader.readInt32() {
                result = Api.parse(reader, signature: signature) as? Api.ephemeral.WelcomeMessages
            }
            return result
        })
    }
}
