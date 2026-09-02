package com.dokeraj.androtainer

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Observer
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.dokeraj.androtainer.adapter.StacksAdapter
import com.dokeraj.androtainer.databinding.FragmentStacksBinding
import com.dokeraj.androtainer.globalvars.GlobalApp
import com.dokeraj.androtainer.globalvars.StatsHistoryStore
import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.Stack
import com.dokeraj.androtainer.models.StackSortField
import com.dokeraj.androtainer.models.StackStateFilter
import com.dokeraj.androtainer.models.StackWithContainers
import com.dokeraj.androtainer.util.DataState
import com.dokeraj.androtainer.util.StackComposer
import com.dokeraj.androtainer.util.StackListOrganizer
import com.dokeraj.androtainer.viewmodels.DockerListerViewModel
import com.dokeraj.androtainer.viewmodels.StackStateEvent
import com.dokeraj.androtainer.viewmodels.StacksViewModel
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale

/**
 * Stacks for the current environment, with their containers resolved from the
 * compose-project label.
 *
 * Container membership is read from the shared, activity-scoped
 * DockerListerViewModel rather than re-fetching: the container list is already
 * loaded and already carries the label, so grouping costs no extra request.
 *
 * Filter, sort and search all run on this side. Portainer has no endpoint that
 * could answer any of them - stack membership, running counts and health are all
 * derived client-side from the container list - and with that list already in
 * hand there is nothing to gain by asking the server anyway.
 */
@AndroidEntryPoint
class StacksFragment : Fragment(R.layout.fragment_stacks) {

    private var _binding: FragmentStacksBinding? = null
    private val binding get() = _binding!!

    private val stacksModel: StacksViewModel by viewModels()
    private var adapter: StacksAdapter? = null

    private var stacks: List<Stack> = emptyList()
    private var containers: List<Kontainer> = emptyList()
    private var busy: MutableSet<String> = mutableSetOf()
    private var statsHistory: Map<String, com.dokeraj.androtainer.models.StatsSeries> = emptyMap()
    private var searchTerm: String? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentStacksBinding.bind(view)

        val globActivity = activity as MainActiviy
        val globalVars = globActivity.application as GlobalApp

        adapter = StacksAdapter(
            onOpen = { item ->
                findNavController().navigate(
                    StacksFragmentDirections.actionStacksFragmentToStackDetailsFragment(
                        stackName = item.stack?.name ?: item.name,
                        stackId = item.stack?.id ?: -1))
            },
            onRedeploy = { item, pullImage ->
                confirmRedeploy(globalVars, item, pullImage)
            })
        binding.rvStacks.layoutManager = LinearLayoutManager(requireContext())
        binding.rvStacks.adapter = adapter

        binding.srlStacks.setOnRefreshListener { loadStacks(globalVars) }

        initFilter(globActivity, globalVars)
        initSort(globActivity, globalVars)
        initSearch()

        // Same history the container list records; stacks just sum it.
        statsHistory = StatsHistoryStore.read(requireContext())
        adapter?.updateHistory(statsHistory, chartsEnabled(globalVars))

        // Containers come from the shared list ViewModel.
        val listModel = androidx.lifecycle.ViewModelProvider(requireActivity())
            .get(DockerListerViewModel::class.java)
        // Per sweep, not per container: this deserializes the whole history blob,
        // which is far too expensive to run once for each of ~40 samples.
        listModel.statsSweepDone.observe(viewLifecycleOwner, Observer {
            statsHistory = StatsHistoryStore.read(requireContext())
            adapter?.updateHistory(statsHistory, chartsEnabled(globalVars))
        })

        listModel.dataState.observe(viewLifecycleOwner, Observer { ds ->
            val data = when (ds) {
                is DataState.Success<*> -> ds.data as? List<*>
                is DataState.CardSuccess<*> -> ds.data as? List<*>
                else -> null
            }
            @Suppress("UNCHECKED_CAST")
            data?.filterIsInstance<Kontainer>()?.let {
                containers = it
                render()
            }
        })

        stacksModel.dataState.observe(viewLifecycleOwner, Observer { ds ->
            when (ds) {
                is DataState.Loading -> binding.srlStacks.isRefreshing = true
                is DataState.Success -> {
                    binding.srlStacks.isRefreshing = false
                    stacks = ds.data
                    render()
                }
                is DataState.Error -> {
                    // Not the same thing as an environment with no stacks: the
                    // list keeps whatever it last had, so saying "none here"
                    // would contradict the rows still on screen.
                    binding.srlStacks.isRefreshing = false
                    globActivity.showGenericSnack(requireContext(), requireView(),
                        getString(R.string.stacks_load_failed),
                        R.color.md_theme_onError, R.color.status_exited)
                }
                is DataState.CardSuccess -> {
                    val name = busy.firstOrNull()
                    busy.clear(); adapter?.setBusy(busy)
                    name?.let {
                        globActivity.showGenericSnack(requireContext(), requireView(),
                            getString(R.string.stack_redeploy_done, it),
                            R.color.md_theme_onError, R.color.status_running)
                    }
                    loadStacks(globalVars)
                }
                is DataState.CardError -> {
                    val name = busy.firstOrNull()
                    busy.clear(); adapter?.setBusy(busy)
                    globActivity.showGenericSnack(requireContext(), requireView(),
                        getString(R.string.stack_redeploy_failed, name.orEmpty()),
                        R.color.md_theme_onError, R.color.status_exited)
                }
                else -> Unit
            }
        })

        loadStacks(globalVars)
    }

    private fun chartsEnabled(globalVars: GlobalApp): Boolean =
        globalVars.appSettings?.cardCharts ?: true

    private fun loadStacks(globalVars: GlobalApp) {
        val user = globalVars.currentUser ?: return
        stacksModel.setStateEvent(StackStateEvent.GetStacks(
            jwt = user.jwt,
            url = getString(R.string.getStacks)
                .replace("{baseUrl}", user.serverUrl.removeSuffix("/")),
            isUsingApiKey = user.isUsingApiKey))
    }

    /* -------------------------- filter / sort / search -------------------------- */

    private fun initFilter(globActivity: MainActiviy, globalVars: GlobalApp) {
        refreshFilterLabel(globalVars)

        binding.btnStackFilterState.setOnClickListener { anchor ->
            val selected =
                (globalVars.appSettings?.stackStateFilters ?: emptyList()).toMutableSet()
            val popup = PopupMenu(
                ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_AndroTainer_PopupMenu),
                anchor)
            StackStateFilter.entries.forEachIndexed { i, f ->
                popup.menu.add(0, i, i, stateFilterLabel(f)).apply {
                    isCheckable = true
                    isChecked = f in selected
                }
            }
            popup.setOnMenuItemClickListener { item ->
                val f = StackStateFilter.entries[item.itemId]
                if (f in selected) selected.remove(f) else selected.add(f)
                globActivity.setGlobalAppSettings(stackStateFilters = selected.toList())
                refreshFilterLabel(globalVars)
                render()
                item.isChecked = f in selected
                // false keeps the menu open, so several buckets can be picked in
                // one visit rather than one reopen per selection.
                false
            }
            popup.show()
        }
    }

    private fun stateFilterLabel(f: StackStateFilter): String = getString(when (f) {
        StackStateFilter.RUNNING -> R.string.stacks_filter_running
        StackStateFilter.PARTIAL -> R.string.stacks_filter_partial
        StackStateFilter.STOPPED -> R.string.stacks_filter_stopped
        StackStateFilter.UNHEALTHY -> R.string.stacks_filter_unhealthy
        StackStateFilter.INACTIVE -> R.string.stacks_filter_inactive
        StackStateFilter.UNMANAGED -> R.string.stacks_filter_unmanaged
    })

    /** An active filter reads as a selected state, not just a different label. */
    private fun refreshFilterLabel(globalVars: GlobalApp) {
        val filters = globalVars.appSettings?.stackStateFilters ?: emptyList()
        val button: MaterialButton = binding.btnStackFilterState
        button.text =
            if (filters.isEmpty()) getString(R.string.stacks_filter_state)
            else getString(R.string.stacks_filter_state_count, filters.size)

        val active = filters.isNotEmpty()
        val bgAttr = if (active) com.google.android.material.R.attr.colorPrimaryContainer
        else com.google.android.material.R.attr.colorSurfaceContainerHigh
        val fgAttr = if (active) com.google.android.material.R.attr.colorOnPrimaryContainer
        else com.google.android.material.R.attr.colorOnSurface
        button.backgroundTintList =
            ColorStateList.valueOf(MaterialColors.getColor(button, bgAttr))
        val content = MaterialColors.getColor(button, fgAttr)
        button.setTextColor(content)
        button.iconTint = ColorStateList.valueOf(content)
    }

    /** sort menu: re-selecting the active field toggles direction */
    private fun initSort(globActivity: MainActiviy, globalVars: GlobalApp) {
        updateSortLabel(globalVars)

        binding.btnStackSort.setOnClickListener { anchor ->
            val popup = PopupMenu(
                ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_AndroTainer_PopupMenu),
                anchor)
            popup.menuInflater.inflate(R.menu.menu_stack_sort, popup.menu)

            val currentField = globalVars.appSettings?.stackSortField ?: StackSortField.NAME
            val currentAsc = globalVars.appSettings?.stackSortAscending ?: true
            val arrow = if (currentAsc) "▲" else "▼"
            val itemByField = mapOf(
                StackSortField.NAME to popup.menu.findItem(R.id.stackSortByName),
                StackSortField.CONTAINERS to popup.menu.findItem(R.id.stackSortByContainers),
                StackSortField.RUNNING to popup.menu.findItem(R.id.stackSortByRunning),
                StackSortField.UPDATED to popup.menu.findItem(R.id.stackSortByUpdated),
            )
            itemByField[currentField]?.let { it.title = "${it.title} $arrow" }

            popup.setOnMenuItemClickListener { item ->
                val picked = when (item.itemId) {
                    R.id.stackSortByName -> StackSortField.NAME
                    R.id.stackSortByContainers -> StackSortField.CONTAINERS
                    R.id.stackSortByRunning -> StackSortField.RUNNING
                    R.id.stackSortByUpdated -> StackSortField.UPDATED
                    else -> return@setOnMenuItemClickListener false
                }
                // Name reads best A-Z; counts and dates read best biggest/newest first.
                val ascending = if (picked == currentField) !currentAsc
                else picked == StackSortField.NAME
                globActivity.setGlobalAppSettings(
                    stackSortField = picked, stackSortAscending = ascending)
                updateSortLabel(globalVars, picked, ascending)
                render()
                binding.rvStacks.scrollToPosition(0)
                true
            }
            popup.show()
        }
    }

    private fun updateSortLabel(
        globalVars: GlobalApp,
        field: StackSortField = globalVars.appSettings?.stackSortField ?: StackSortField.NAME,
        ascending: Boolean = globalVars.appSettings?.stackSortAscending ?: true,
    ) {
        val fieldLabel = getString(when (field) {
            StackSortField.NAME -> R.string.stacks_sort_short_name
            StackSortField.CONTAINERS -> R.string.stacks_sort_short_containers
            StackSortField.RUNNING -> R.string.stacks_sort_short_running
            StackSortField.UPDATED -> R.string.stacks_sort_short_updated
        })
        binding.btnStackSort.text = getString(
            R.string.sort_button_label, fieldLabel, if (ascending) "↑" else "↓")
    }

    private fun initSearch() {
        binding.etStackSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {}
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchTerm = s?.toString()?.lowercase(Locale.getDefault())
                    ?.takeIf { it.isNotEmpty() }
                render()
            }
        })
    }

    /* ---------------------------------- redeploy -------------------------------- */

    /**
     * Confirm, then redeploy.
     *
     * The dialog names which of the two it is about to do: from the row the only
     * difference between them is which menu entry was tapped, and one of them
     * re-pulls every image in the stack.
     */
    private fun confirmRedeploy(
        globalVars: GlobalApp,
        item: StackWithContainers,
        pullImage: Boolean,
    ) {
        val stack = item.stack ?: return
        val user = globalVars.currentUser ?: return
        val base = user.serverUrl.removeSuffix("/")

        fun url(res: Int) = getString(res)
            .replace("{baseUrl}", base)
            .replace("{stackId}", stack.id.toString())

        val title = getString(
            if (pullImage) R.string.stack_redeploy_title_pull else R.string.stack_redeploy_title,
            stack.name)
        val body = getString(when {
            stack.isGitBacked && pullImage -> R.string.stack_redeploy_body_git_pull
            stack.isGitBacked -> R.string.stack_redeploy_body_git
            pullImage -> R.string.stack_redeploy_body_pull
            else -> R.string.stack_redeploy_body_file
        })

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(body)
            .setNegativeButton(R.string.cancel) { d, _ -> d.dismiss() }
            .setPositiveButton(
                if (pullImage) R.string.stack_redeploy_pull else R.string.stack_redeploy) { _, _ ->
                busy = mutableSetOf(item.name)
                adapter?.setBusy(busy)
                stacksModel.setStateEvent(StackStateEvent.Redeploy(
                    jwt = user.jwt,
                    isUsingApiKey = user.isUsingApiKey,
                    stackId = stack.id,
                    endpointId = stack.endpointId,
                    stackUrl = url(R.string.getStack),
                    stackFileUrl = url(R.string.getStackFile),
                    gitRedeployUrl = url(R.string.redeployGitStack),
                    updateUrl = url(R.string.updateStack),
                    pullImage = pullImage))
            }
            .show()
    }

    private fun render() {
        val globalVars = (activity as MainActiviy).application as GlobalApp
        val settings = globalVars.appSettings

        val composed = StackComposer.compose(stacks, containers)

        val filtered = StackListOrganizer.filter(
            composed,
            (settings?.stackStateFilters ?: emptyList()).toSet(),
            searchTerm)

        val ordered = StackListOrganizer.sort(
            filtered,
            settings?.stackSortField ?: StackSortField.NAME,
            settings?.stackSortAscending ?: true)

        adapter?.submitList(ordered)

        // "Nothing here" and "nothing matches" are different problems with
        // different fixes, so they get different sentences.
        binding.tvStacksEmpty.visibility = if (ordered.isEmpty()) View.VISIBLE else View.GONE
        binding.tvStacksEmpty.text = getString(
            if (composed.isEmpty()) R.string.stacks_empty else R.string.stacks_empty_filtered)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvStacks.adapter = null
        adapter = null
        _binding = null
    }
}
