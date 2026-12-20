package com.example.chatnova.data.call

import androidx.annotation.Keep

@Keep
data class CallSession(
    var id: String = "",
    var callerUid: String = "",
    var callerName: String = "",
    var receiverUid: String = "",
    var receiverName: String = "",
    var callType: String = "AUDIO",
    var status: String = "RINGING",
    var offerSdp: String = "",
    var answerSdp: String = "",
    var createdAt: Long = 0L,
    var acceptedAt: Long = 0L,
    var endedAt: Long = 0L
) {
    companion object {
        const val TYPE_AUDIO = "AUDIO"
        const val TYPE_VIDEO = "VIDEO"

        const val STATUS_RINGING = "RINGING"
        const val STATUS_ACCEPTED = "ACCEPTED"
        const val STATUS_REJECTED = "REJECTED"
        const val STATUS_ENDED = "ENDED"
        const val STATUS_MISSED = "MISSED"
        const val STATUS_BUSY = "BUSY"
    }
}

@Keep
data class CallIceCandidate(
    var sdp: String = "",
    var sdpMid: String? = null,
    var sdpMLineIndex: Int = 0,
    var createdAt: Long = 0L
)
