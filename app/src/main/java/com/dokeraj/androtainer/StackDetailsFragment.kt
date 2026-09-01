package com.dokeraj.androtainer

import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.LinearLayoutManager
import com.dokeraj.androtainer.adapter.DockerContainerAdapter
import com.dokeraj.androtainer.databinding.FragmentStackDetailsBinding
import com.dokeraj.androtainer.globalvars.GlobalApp
import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.Stack
import com.dokeraj.androtainer.util.DataState
import com.dokeraj.androtainer.util.RelativeTime
import com.dokeraj.androtainer.util.StackComposer
import com.dokeraj.androtainer.viewmodels.DockerListerViewModel
import com.dokeraj.androtainer.viewmodels.StackStateEvent
import com.dokeraj.androtainer.viewmodels.StacksViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint

/**
 * One stack: its metadata, its containers, and the redeploy action.
 *
 * Member containers reuse DockerContainerAdapter so a container looks identical
 * wherever it appears, and tapping one opens the same details screen.
 */
@AndroidEntryPoint
class StackDetailsFragment : Fragment(R.layout.fragment_stack_details) {

    private val args: StackDetailsFragmentArgs by navArgs()
    private val stacksModel: StacksViewModel by viewModels()

    private var _binding: FragmentStackDetailsBinding? = null
    private val binding get() = _binding!!

    private var stack: Stack? = null
    private var containers: List<Kontainer> = emptyList()
    private var adapter: DockerContainerAdapter? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentStackDetailsBinding.bind(view)

        val globActivity = activity as MainActiviy
        val globalVars = globActivity.application as GlobalApp
        val user = globalVars.currentUser

        binding.tbStackDetails.title = args.stackName
        binding.tbStackDetails.navigationIcon =
            ContextCompat.getDrawable(requireContext(), R.drawable.ic_back)
        binding.tbStackDetails.setNavigationOnClickListener { findNavController().popBackStack() }

        val listModel = ViewModelProvider(requireActivity()).get(DockerListerViewModel::class.java)
        adapter = DockerContainerAdapter(
            baseUrl = user?.serverUrl.orEmpty(),
            jwt = user?.jwt.orEmpty(),
            isUsingApiKey = user?.isUsingApiKey ?: false,
            endpointId = user?.currentEndpoint?.id ?: -1,
            globalApp = globalVars,
            context = requireContext(),
            frag = null,
            dataViewModel = listModel,
            onOpenContainer = { container ->
                listModel.setStateEvent(
                    com.dokeraj.androtainer.viewmodels.MainStateEvent.SetNone)
                findNavController().navigate(
                    StackDetailsFragmentDirections
                        .actionStackDetailsFragmentToDockerContainerDetailsFragment(container))
            },
            showStackTag = false)
        binding.rvStackContainers.layoutManager = LinearLayoutManager(requireContext())
        binding.rvStackContainers.adapter = adapter

        listModel.dataState.observe(viewLifecycleOwner, Observer { ds ->
            val list = when (ds) {
                is DataState.Success<*> -> ds.data as? List<*>
                is DataState.CardSuccess<*> -> ds.data as? List<*>
                is DataState.CardLoading<*> -> ds.data as? List<*>
                else -> null
            }
            list?.filterIsInstance<Kontainer>()?.let {
                containers = it.filter { c ->
                    (c.stackName ?: StackComposer.NO_STACK_KEY)
                        .equals(args.stackName, ignoreCase = true) ||
                        (args.stackId == -1 && c.stackName == null &&
                            args.stackName == getString(R.string.stack_no_stack))
                }
                render()
            }
        })

        stacksModel.dataState.observe(viewLifecycleOwner, Observer { ds ->
            when (ds) {
                is DataState.Success -> {
                    stack = ds.data.firstOrNull { it.id == args.stackId }
                    render()
                }
                is DataState.CardLoading -> setBusy(true)
                is DataState.CardSuccess -> {
                    setBusy(false)
                    globActivity.showGenericSnack(requireContext(), requireView(),
                        getString(R.string.stack_redeploy_done, args.stackName),
                        R.color.md_theme_onError, R.color.status_running)
                    loadStacks(globalVars)
                }
                is DataState.CardError -> {
                    setBusy(false)
                    globActivity.showGenericSnack(requireContext(), requireView(),
                        getString(R.string.stack_redeploy_failed, args.stackName),
                        R.color.md_theme_onError, R.color.status_exited)
                }
                else -> Unit
            }
        })

        // Same live stats the list shows, so rows are not stuck on placeholders.
        listModel.statsState.observe(viewLifecycleOwner, Observer { stats ->
            adapter?.updateStats(stats ?: emptyMap())
        })

        binding.btnStackRedeploy.setOnClickListener { anchor ->
            // Same two choices the list row offers, so the action means the same
            // thing wherever it is reached from.
            val popup = PopupMenu(
                ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_AndroTainer_PopupMenu),
                anchor)
            popup.menu.add(0, MENU_REDEPLOY, 0, R.string.stack_redeploy)
            popup.menu.add(0, MENU_REDEPLOY_PULL, 1, R.string.stack_redeploy_pull)
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_REDEPLOY -> confirmRedeploy(globalVars, pullImage = false)
                    MENU_REDEPLOY_PULL -> confirmRedeploy(globalVars, pullImage = true)
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
            popup.show()
        }
        loadStacks(globalVars)
    }

    private fun loadStacks(globalVars: GlobalApp) {
        val user = globalVars.currentUser ?: return
        stacksModel.setStateEvent(StackStateEvent.GetStacks(
            jwt = user.jwt,
            url = getString(R.string.getStacks)
                .replace("{baseUrl}", user.serverUrl.removeSuffix("/")),
            isUsingApiKey = user.isUsingApiKey))
    }

    private fun setBusy(busy: Boolean) {
        binding.piStackRedeploy.visibility = if (busy) View.VISIBLE else View.GONE
        binding.btnStackRedeploy.isEnabled = !busy && stack != null
    }

    private fun render() {
        val s = stack
        val running = containers.count { it.state == com.dokeraj.androtainer.models.ContainerStateType.RUNNING }

        binding.tvStackFactState.text =
            getString(R.string.stack_summary, running, containers.size)

        binding.tvStackFactType.text = when {
            s == null -> getString(R.string.stack_unmanaged)
            s.isSwarm -> getString(R.string.stack_swarm)
            else -> getString(R.string.stack_compose) + " · " +
                getString(if (s.isActive) R.string.stack_active else R.string.stack_inactive)
        }

        if (s?.isGitBacked == true) {
            binding.llStackGit.visibility = View.VISIBLE
            binding.tvStackFactRepo.text =
                s.gitUrl.orEmpty() + (s.gitBranch?.let { " · $it" } ?: "")
        } else {
            binding.llStackGit.visibility = View.GONE
        }

        binding.tvStackFactUpdated.text =
            s?.updateDate?.takeIf { it > 0 }?.let { RelativeTime.short(it) }
                ?: getString(R.string.fact_none)
        binding.tvStackFactEnv.text =
            if (s == null) getString(R.string.fact_none)
            else getString(R.string.stack_env_count, s.env.size)

        val networks = containers.map { it.hostConfig.networkMode }
            .filter { it.isNotBlank() }.distinct()
        binding.tvStackFactNetworks.text =
            if (networks.isEmpty()) getString(R.string.fact_none) else networks.joinToString("\n")

        val ports = containers.flatMap { c -> c.ports.mapNotNull { it.publicPort } }
            .filter { it.isNotBlank() }.distinct().sortedBy { it.toIntOrNull() ?: 0 }
        binding.tvStackFactPorts.text =
            if (ports.isEmpty()) getString(R.string.fact_no_ports)
            else ports.joinToString("  ·  ") { ":$it" }

        // Compose projects Portainer does not manage have no stack id, so there
        // is nothing to redeploy against - say why rather than showing a dead button.
        binding.tvStackUnmanaged.visibility = if (s == null) View.VISIBLE else View.GONE
        binding.btnStackRedeploy.visibility = if (s == null) View.GONE else View.VISIBLE
        // One label for both modes now: the menu behind it names them.
        binding.btnStackRedeploy.text = getString(R.string.stack_redeploy)
        binding.btnStackRedeploy.isEnabled = s != null

        adapter?.submitList(containers.sortedBy { it.name })
    }

    private fun confirmRedeploy(globalVars: GlobalApp, pullImage: Boolean) {
        val s = stack ?: return
        val user = globalVars.currentUser ?: return
        val base = user.serverUrl.removeSuffix("/")

        fun url(res: Int) = getString(res)
            .replace("{baseUrl}", base)
            .replace("{stackId}", s.id.toString())

        val title = getString(
            if (pullImage) R.string.stack_redeploy_title_pull else R.string.stack_redeploy_title,
            s.name)
        val body = getString(when {
            s.isGitBacked && pullImage -> R.string.stack_redeploy_body_git_pull
            s.isGitBacked -> R.string.stack_redeploy_body_git
            pullImage -> R.string.stack_redeploy_body_pull
            else -> R.string.stack_redeploy_body_file
        })

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(body)
            .setNegativeButton(R.string.cancel) { d, _ -> d.dismiss() }
            .setPositiveButton(
                if (pullImage) R.string.stack_redeploy_pull else R.string.stack_redeploy) { _, _ ->
                setBusy(true)
                stacksModel.setStateEvent(StackStateEvent.Redeploy(
                    jwt = user.jwt,
                    isUsingApiKey = user.isUsingApiKey,
                    stackId = s.id,
                    endpointId = s.endpointId,
                    stackUrl = url(R.string.getStack),
                    stackFileUrl = url(R.string.getStackFile),
                    gitRedeployUrl = url(R.string.redeployGitStack),
                    updateUrl = url(R.string.updateStack),
                    pullImage = pullImage))
            }
            .show()
    }

    private companion object {
        const val MENU_REDEPLOY = 1
        const val MENU_REDEPLOY_PULL = 2
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvStackContainers.adapter = null
        adapter = null
        _binding = null
    }
}
