package com.example.hotspot.networking

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatProtocolCodecTest {
    @Test fun textEventRoundTripsExpiryAndReadDelete() {
        val source = ChatEvent.Text("message-123", "hello", "reply-123", 1_800_000_000_000L, true)
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }

    @Test fun typingEventRoundTrips() {
        val source = ChatEvent.Typing(true)
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }


    @Test fun typingEventCarriesDisplayName() {
        val source = ChatEvent.Typing(true, "Asadur")
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }

    @Test fun webrtcCallOfferRoundTrips() {
        val source = ChatEvent.CallSignal(
            callId = "call-12345678",
            action = "offer",
            isVideo = true,
            sdpType = "offer",
            sdp = "v=0\r\no=- 1 1 IN IP4 127.0.0.1"
        )
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }

    @Test fun webrtcIceCandidateRoundTrips() {
        val source = ChatEvent.CallSignal(
            callId = "call-12345678",
            action = "candidate",
            isVideo = false,
            candidate = "candidate:1 1 UDP 2122260223 192.168.43.10 50000 typ host",
            sdpMid = "0",
            sdpMLineIndex = 0
        )
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }

    @Test fun deliveryReceiptRoundTrips() {
        val source = ChatEvent.Receipt("message-123", ChatEvent.Receipt.State.DELIVERED)
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }

    @Test fun profileEventRoundTripsEmojiAvatar() {
        val source = ChatEvent.Profile("device-123", "Test User", "🦊")
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }

    @Test fun profileEventRoundTripsCompressedPhotoAvatar() {
        val source = ChatEvent.Profile("device-123", "Test User", "🦊", "aGVsbG8taW1hZ2U=")
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }

    @Test fun profileEventRejectsOversizedPhotoAvatar() {
        val payload = "{\"type\":\"profile\",\"device\":\"device-123\",\"username\":\"Test\",\"avatarImage\":\"${"a".repeat(80_001)}\"}"
        assertEquals(null, ChatProtocolCodec.decode(payload))
    }

    @Test fun deleteEventRoundTripsIds() {
        val source = ChatEvent.Delete(listOf("message-123", "message-456"), true)
        assertEquals(source, ChatProtocolCodec.decode(ChatProtocolCodec.encode(source)))
    }

    @Test fun oversizedPayloadIsRejected() {
        assertEquals(null, ChatProtocolCodec.decode(" ".repeat(1_400_001)))
    }

    @Test fun malformedEventIsRejected() {
        assertEquals(null, ChatProtocolCodec.decode("{\"type\":\"text\",\"id\":\"x\",\"text\":\"hi\"}"))
    }
}
