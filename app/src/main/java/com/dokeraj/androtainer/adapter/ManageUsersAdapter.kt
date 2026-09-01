package com.dokeraj.androtainer.adapter

import android.content.Context
import android.graphics.BlendMode
import android.graphics.BlendModeColorFilter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.RecyclerView
import com.dokeraj.androtainer.MainActiviy
import com.dokeraj.androtainer.R
import com.dokeraj.androtainer.databinding.UsersCardItemBinding
import com.dokeraj.androtainer.dialogs.DeleteCurrentUserDiag
import com.dokeraj.androtainer.models.Credential
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Saved servers/accounts.
 *
 * Removal is a long press, not a button: it is a rare, irreversible action, and
 * a delete control repeated down every row dominated a screen that mostly just
 * needs to be read. The note above the list says so, so it is not a secret.
 */
class ManageUsersAdapter(
    private var credentials: List<Credential>,
    val curLoggedUserKey: String,
    val mainActivity: MainActiviy,
    private val context: Context,
    val fragmentManager: FragmentManager,
) :
    RecyclerView.Adapter<ManageUsersAdapter.UsersViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UsersViewHolder {
        val binding = UsersCardItemBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return UsersViewHolder(binding)
    }

    override fun onBindViewHolder(holder: UsersViewHolder, position: Int) {
        val currentItem: Credential = credentials[position]

        holder.tvServerUrl.text = currentItem.serverUrl
        holder.tvUsername.text = currentItem.username

        holder.cardHolderLayout.background.colorFilter =
            BlendModeColorFilter(ContextCompat.getColor(context,
                R.color.md_theme_surfaceContainerHighest), BlendMode.SRC)

        if ("${currentItem.serverUrl}.${currentItem.username}" == curLoggedUserKey)
            holder.tvCurrentUser.visibility = View.VISIBLE
        else
            holder.tvCurrentUser.visibility = View.GONE

        holder.tvApiUser.visibility = if (currentItem.isUsingApiKey) View.VISIBLE else View.GONE


        holder.itemView.setOnLongClickListener {
            if (mainActivity.isUserCurrentlyLoggedIn(currentItem)) {
                // The logged-in account gets its own dialog: deleting it also
                // logs you out and sends you back to the login screen.
                DeleteCurrentUserDiag(currentItem).show(fragmentManager, "Choose wisely")
            } else {
                MaterialAlertDialogBuilder(context)
                    .setTitle(context.getString(R.string.users_delete_title, currentItem.username))
                    .setMessage(R.string.users_delete_body)
                    .setNegativeButton(R.string.cancel) { d, _ -> d.dismiss() }
                    .setPositiveButton(R.string.delete) { _, _ ->
                        val index = credentials.indexOfFirst {
                            "${it.serverUrl}.${it.username}" ==
                                "${currentItem.serverUrl}.${currentItem.username}"
                        }
                        if (index >= 0) removeUser(currentItem, index)
                        mainActivity.deleteUser(currentItem)
                    }
                    .show()
            }
            true
        }
    }

    override fun getItemCount() = credentials.size

    class UsersViewHolder(
        val binding: UsersCardItemBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        val tvServerUrl: TextView = binding.tvServerUrl
        val tvUsername: TextView = binding.tvCardUsername
        val tvCurrentUser: TextView = binding.tvLoggedUserWarrning
        val cardHolderLayout: ConstraintLayout = binding.usersCardHolderLayout
        val tvApiUser: TextView = binding.tvIsUserApiKey
    }

    fun removeUser(currentItem: Credential, position: Int) {
        val newCreds: List<Credential> = credentials.filterNot {
            "${it.serverUrl}.${it.username}" == "${currentItem.serverUrl}.${currentItem.username}"
        }
        credentials = newCreds
        notifyItemRemoved(position)
        notifyItemRangeChanged(position, itemCount)
    }
}