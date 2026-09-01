package com.dokeraj.androtainer

import android.os.Bundle
import android.view.View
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
import com.dokeraj.androtainer.util.DataState
import com.dokeraj.androtainer.util.StackComposer
import com.dokeraj.androtainer.viewmodels.DockerListerViewModel
import com.dokeraj.androtainer.viewmodels.StackStateEvent
import com.dokeraj.androtainer.viewmodels.StacksViewModel
import dagger.hilt.android.AndroidEntryPoint

/**
 * Stacks for the current environment, with their containers resolved from the
 * compose-project label.
 *
 * Container membership is read from the shared, activity-scoped
 * DockerListerViewModel rather than re-fetching: the container list is already
 * loaded and already carries the label, so grouping costs no extra request.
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

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentStacksBinding.bind(view)

        val globActivity = activity as MainActiviy
        val globalVars = globActivity.application as GlobalApp

        adapter = StacksAdapter(onOpen = { item ->
            findNavController().navigate(
                StacksFragmentDirections.actionStacksFragmentToStackDetailsFragment(
                    stackName = item.stack?.name ?: item.name,
                    stackId = item.stack?.id ?: -1))
        })
        binding.rvStacks.layoutManager = LinearLayoutManager(requireContext())
        binding.rvStacks.adapter = adapter

        binding.srlStacks.setOnRefreshListener { loadStacks(globalVars) }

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
                    binding.srlStacks.isRefreshing = false
                    globActivity.showGenericSnack(requireContext(), requireView(),
                        getString(R.string.stacks_empty),
                        R.color.md_theme_onError, R.color.status_unhealthy)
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

    private fun render() {
        val composed = StackComposer.compose(
            stacks, containers, getString(R.string.stack_no_stack))
        adapter?.submitList(composed)
        binding.tvStacksEmpty.visibility =
            if (composed.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvStacks.adapter = null
        adapter = null
        _binding = null
    }
}
