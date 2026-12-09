//! Hash of the body cell of a signed wallet message, as `sendTransfer.*MessageBodyHash`.
//!
//! Matches iOS `walletBocBodyHash`: the message is an external-in (`10`) or internal
//! (`0`) message; an inline body is the remainder of the root cell after the header and
//! the optional `StateInit`, a referenced body is that cell. The hash is the standard
//! cell representation hash, encoded as padded standard base64.

use base64::Engine as _;
use base64::engine::general_purpose::STANDARD;
use ton::block_tlb::{CommonMsgInfo, Msg};
use ton::ton_core::cell::TonCell;
use ton::ton_core::traits::tlb::TLB as _;
use ton_connect_core::validate_single_root_boc;

pub fn message_body_hash(boc_base64: &str) -> Option<String> {
    let bytes = STANDARD.decode(boc_base64.trim()).ok()?;
    validate_single_root_boc(&bytes).ok()?;
    let message = Msg::<TonCell>::from_boc(bytes).ok()?;
    if matches!(message.info, CommonMsgInfo::ExtOut(_)) {
        return None;
    }
    let hash = message.body.value.hash().ok()?;
    Some(STANDARD.encode(hash.as_slice()))
}
