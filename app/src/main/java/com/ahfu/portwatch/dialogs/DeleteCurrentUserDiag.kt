package com.ahfu.portwatch.dialogs

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.DialogFragment
import androidx.navigation.fragment.findNavController
import com.ahfu.portwatch.MainActiviy
import com.ahfu.portwatch.ManageUsersListerFragmentDirections
import com.ahfu.portwatch.R
import com.ahfu.portwatch.databinding.FragmentDeleteCurrentUserDialogBinding
import com.ahfu.portwatch.models.Credential
import io.noties.markwon.Markwon

class DeleteCurrentUserDiag(
    val selectedUser: Credential,
) : DialogFragment() {
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val binding = FragmentDeleteCurrentUserDialogBinding.inflate(
            inflater,
            container,
            false
        )

        val mainActivity: MainActiviy = (activity as MainActiviy?)!!

        val markwon = Markwon.builder(requireContext()).build()
        markwon.setMarkdown(
            binding.tvDiagExplanation,
            getString(R.string.dialogWarning)
        )

        binding.btnDeleteUserCancel.setOnClickListener {
            dismiss()
        }

        binding.btnDeleteUserContinue.setOnClickListener {
            mainActivity.deleteUser(selectedUser)
            mainActivity.setLogoutMsg("Logged in user `${selectedUser.username}` was deleted")

            dismiss()
            val action =
                ManageUsersListerFragmentDirections.actionUsersListerFragmentToHomeFragment()
            findNavController().navigate(action)
        }

        return binding.root
    }
}