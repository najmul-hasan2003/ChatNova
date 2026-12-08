package com.example.chatnova.ui.group

import android.content.Intent
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.chatnova.data.model.GroupChat
import com.example.chatnova.databinding.ItemGroupBinding

class GroupAdapter(
    private val onGroupClick: (GroupChat) -> Unit
) : RecyclerView.Adapter<GroupAdapter.GroupViewHolder>() {

    private val groups = mutableListOf<GroupChat>()

    inner class GroupViewHolder(
        val binding: ItemGroupBinding
    ) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): GroupViewHolder {
        val binding = ItemGroupBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return GroupViewHolder(binding)
    }

    override fun onBindViewHolder(
        holder: GroupViewHolder,
        position: Int
    ) {
        val group = groups[position]

        holder.binding.tvGroupName.text = group.name
        holder.binding.tvGroupMembers.text =
            "${group.members.size} members"

        holder.binding.tvGroupLastMessage.text =
            group.lastMessage.ifBlank { "Start a conversation" }

        holder.binding.root.setOnClickListener {
            onGroupClick(group)
        }
    }

    override fun getItemCount(): Int = groups.size

    fun submitList(newGroups: List<GroupChat>) {
        groups.clear()
        groups.addAll(newGroups)
        notifyDataSetChanged()
    }
}
