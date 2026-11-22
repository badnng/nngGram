package com.badnng.moe.chat

/** Look up visible and mounted rows without walking the loaded history during layout. */
internal class ConversationHistoryIndex(private val messages: List<ChatMessage>) {
    private val indicesById = HashMap<Long, Int>(messages.size)
    private val idsByPresentation = HashMap<Long, Long>(messages.size)

    init {
        messages.forEachIndexed { index, message ->
            indicesById[message.id] = index
            idsByPresentation[message.presentationId] = message.id
        }
    }

    fun messageIdAtPresentation(presentationId: Long): Long? = idsByPresentation[presentationId]

    fun message(id: Long): ChatMessage? = indicesById[id]?.let(messages::get)

    fun reverseIndex(id: Long): Int = indicesById[id]?.let { messages.lastIndex - it } ?: -1

    fun inHistoryOrder(ids: Set<Long>): List<ChatMessage> =
        ids.mapNotNull(indicesById::get).sorted().map(messages::get)
}
