package com.example.chatnova.ui.chat

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.chatnova.data.model.ChatMessage
import com.example.chatnova.data.model.MessageReaction
import com.example.chatnova.data.repository.ReactionRepository
import com.example.chatnova.databinding.ItemMessageReceivedBinding
import com.example.chatnova.databinding.ItemMessageSentBinding
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MessageAdapter(
    private val chatId: String,
    private val currentUid: String,
    private val onMessageLongClick: (ChatMessage) -> Unit,
    private val onReactionClick: (ChatMessage) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val messages = mutableListOf<ChatMessage>()
    private val reactionRepository = ReactionRepository()

    companion object {
        private const val SENT = 1
        private const val RECEIVED = 2
    }

    inner class SentViewHolder(
        val binding: ItemMessageSentBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        var reactionListener: ListenerRegistration? = null
        var listeningMessageId: String = ""
    }

    inner class ReceivedViewHolder(
        val binding: ItemMessageReceivedBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        var reactionListener: ListenerRegistration? = null
        var listeningMessageId: String = ""
    }

    override fun getItemViewType(position: Int): Int {
        return if (messages[position].senderId == currentUid) SENT else RECEIVED
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): RecyclerView.ViewHolder {

        val inflater = LayoutInflater.from(parent.context)

        return if (viewType == SENT) {
            SentViewHolder(
                ItemMessageSentBinding.inflate(inflater, parent, false)
            )
        } else {
            ReceivedViewHolder(
                ItemMessageReceivedBinding.inflate(inflater, parent, false)
            )
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int
    ) {

        val message = messages[position]

        val time = SimpleDateFormat(
            "hh:mm a",
            Locale.getDefault()
        ).format(Date(message.timestamp))

        when (holder) {

            is SentViewHolder -> {
                val binding = holder.binding

                binding.tvMessageText.text = message.text
                binding.tvMessageTime.text = time

                binding.tvMessageEdited.visibility =
                    if (message.edited) View.VISIBLE else View.GONE

                binding.tvReplyTo.visibility =
                    if (message.replyToText.isNotBlank()) View.VISIBLE else View.GONE

                binding.tvReplyTo.text =
                    if (message.replyToText.isNotBlank()) {
                        "↪ ${message.replyToText}"
                    } else ""

                binding.tvForwardedLabel.visibility =
                    if (message.forwarded) View.VISIBLE else View.GONE

                when {
                    message.seen -> {
                        binding.tvMessageStatus.text = "✓✓"
                        binding.tvMessageStatus.setTextColor(
                            Color.parseColor("#2196F3")
                        )
                    }

                    message.delivered -> {
                        binding.tvMessageStatus.text = "✓✓"
                        binding.tvMessageStatus.setTextColor(Color.GRAY)
                    }

                    else -> {
                        binding.tvMessageStatus.text = "✓"
                        binding.tvMessageStatus.setTextColor(Color.GRAY)
                    }
                }

                binding.root.setOnLongClickListener {
                    onMessageLongClick(message)
                    true
                }

                binding.tvReactions.setOnClickListener {
                    onReactionClick(message)
                }

                listenToReactions(
                    message,
                    holder,
                    binding.tvReactions
                )
            }

            is ReceivedViewHolder -> {
                val binding = holder.binding

                binding.tvMessageText.text = message.text
                binding.tvMessageTime.text = time

                binding.tvReplyTo.visibility =
                    if (message.replyToText.isNotBlank()) View.VISIBLE else View.GONE

                binding.tvReplyTo.text =
                    if (message.replyToText.isNotBlank()) {
                        "↪ ${message.replyToText}"
                    } else ""

                binding.tvForwardedLabel.visibility =
                    if (message.forwarded) View.VISIBLE else View.GONE

                binding.root.setOnLongClickListener {
                    onMessageLongClick(message)
                    true
                }

                binding.tvReactions.setOnClickListener {
                    onReactionClick(message)
                }

                listenToReactions(
                    message,
                    holder,
                    binding.tvReactions
                )
            }
        }
    }

    private fun listenToReactions(
        message: ChatMessage,
        holder: RecyclerView.ViewHolder,
        reactionView: android.widget.TextView
    ) {

        when (holder) {
            is SentViewHolder -> {
                if (holder.listeningMessageId == message.id &&
                    holder.reactionListener != null
                ) return

                holder.reactionListener?.remove()
                holder.reactionListener = null
                holder.listeningMessageId = message.id

                holder.reactionListener = reactionRepository.listenReactions(
                    chatId,
                    message.id,
                    { reactions ->
                        reactionView.post {
                            if (holder.listeningMessageId == message.id) {
                                displayReactions(reactionView, reactions)
                            }
                        }
                    },
                    { }
                )
            }

            is ReceivedViewHolder -> {
                if (holder.listeningMessageId == message.id &&
                    holder.reactionListener != null
                ) return

                holder.reactionListener?.remove()
                holder.reactionListener = null
                holder.listeningMessageId = message.id

                holder.reactionListener = reactionRepository.listenReactions(
                    chatId,
                    message.id,
                    { reactions ->
                        reactionView.post {
                            if (holder.listeningMessageId == message.id) {
                                displayReactions(reactionView, reactions)
                            }
                        }
                    },
                    { }
                )
            }
        }
    }

    private fun displayReactions(
        view: android.widget.TextView,
        reactions: List<MessageReaction>
    ) {

        if (reactions.isEmpty()) {
            view.visibility = View.GONE
            view.text = ""
            return
        }

        val grouped = reactions
            .groupingBy { it.emoji }
            .eachCount()

        view.text = grouped.entries.joinToString("   ") {
            "${it.key} ${it.value}"
        }

        view.visibility = View.VISIBLE
    }

    override fun getItemCount(): Int = messages.size

    fun submitList(newMessages: List<ChatMessage>) {
        messages.clear()
        messages.addAll(newMessages)
        notifyDataSetChanged()
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        when (holder) {
            is SentViewHolder -> {
                holder.reactionListener?.remove()
                holder.reactionListener = null
                holder.listeningMessageId = ""
            }

            is ReceivedViewHolder -> {
                holder.reactionListener?.remove()
                holder.reactionListener = null
                holder.listeningMessageId = ""
            }
        }

        super.onViewRecycled(holder)
    }

    fun clearReactionListeners() {
        // RecyclerView recycled holders release their own listeners.
        // This method is available for Activity cleanup.
    }
}