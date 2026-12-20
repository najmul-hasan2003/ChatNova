package com.example.chatnova.ui.group

import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import com.example.chatnova.data.model.GroupMessage
import com.example.chatnova.databinding.ItemGroupMessageBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GroupMessageAdapter(
    private val currentUid: String,
    private val onLongClick: (GroupMessage) -> Unit,
    private val outgoingBubbleBackground: Int = com.example.chatnova.R.drawable.bg_group_message_sent,
    private val incomingBubbleBackground: Int = com.example.chatnova.R.drawable.bg_group_message_received
) : RecyclerView.Adapter<GroupMessageAdapter.MessageViewHolder>() {

    private val messages = mutableListOf<GroupMessage>()

    inner class MessageViewHolder(
        val binding: ItemGroupMessageBinding
    ) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): MessageViewHolder {
        val binding = ItemGroupMessageBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return MessageViewHolder(binding)
    }

    override fun onBindViewHolder(
        holder: MessageViewHolder,
        position: Int
    ) {
        val message = messages[position]
        val mine = message.senderId == currentUid

        holder.binding.messageContainer.gravity =
            if (mine) Gravity.END else Gravity.START

        holder.binding.tvSenderName.text =
            if (mine) "You" else message.senderName

        holder.binding.tvSenderName.visibility =
            if (mine) android.view.View.GONE else android.view.View.VISIBLE

        holder.binding.tvMessageText.text = message.text

        val time = SimpleDateFormat(
            "hh:mm a",
            Locale.getDefault()
        ).format(Date(message.timestamp))

        holder.binding.tvMessageTime.text =
            time + if (message.edited) " • edited" else ""

        holder.binding.messageBubble.setBackgroundResource(
            if (mine) {
                outgoingBubbleBackground
            } else {
                incomingBubbleBackground
            }
        )

        val context = holder.itemView.context
        holder.binding.tvMessageText.setTextColor(
            androidx.core.content.ContextCompat.getColor(
                context,
                if (mine) com.example.chatnova.R.color.chat_sent_text
                else com.example.chatnova.R.color.text_primary
            )
        )
        holder.binding.tvMessageTime.setTextColor(
            androidx.core.content.ContextCompat.getColor(
                context,
                if (mine) com.example.chatnova.R.color.chat_sent_time
                else com.example.chatnova.R.color.text_secondary
            )
        )

        holder.binding.root.setOnLongClickListener {
            onLongClick(message)
            true
        }
    }

    override fun getItemCount(): Int = messages.size

    fun submitList(newMessages: List<GroupMessage>) {
        messages.clear()
        messages.addAll(newMessages)
        notifyDataSetChanged()
    }
}
