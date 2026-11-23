package com.badnng.moe.chat

const val MAX_ALBUM_ATTACHMENTS = 10

/** One confirmed local photo or video. The selected bytes and any thumbnail share the attachment's lease. */
data class AlbumAttachment(val attachment: LocalAttachment, val asPhoto: Boolean) {
    override fun toString() = "AlbumAttachment(<redacted>)"
}

/** Submission settles locally before native upload and delivery of the album's individual messages. */
enum class AlbumSubmission { ACCEPTED, UNCONFIRMED }
