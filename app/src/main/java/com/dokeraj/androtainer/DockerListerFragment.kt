package com.dokeraj.androtainer

import android.animation.ValueAnimator
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.util.Linkify
import android.view.ContextThemeWrapper
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.PopupMenu
import androidx.activity.addCallback
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.LinearLayoutManager
import com.dokeraj.androtainer.adapter.DockerContainerAdapter
import com.dokeraj.androtainer.adapter.DockerEndpointAdapter
import com.dokeraj.androtainer.databinding.FragmentDockerListerBinding
import com.dokeraj.androtainer.dialogs.ShowHiddenFeaturesDiag
import com.dokeraj.androtainer.globalvars.GlobalApp
import com.dokeraj.androtainer.models.ContainerStateType
import com.dokeraj.androtainer.models.HealthState
import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.KontainerSortField
import com.dokeraj.androtainer.models.KontainerStateFilter
import com.dokeraj.androtainer.models.KontainerStats
import com.dokeraj.androtainer.util.DataState
import android.content.res.ColorStateList
import com.dokeraj.androtainer.globalvars.MonitorStore
import com.dokeraj.androtainer.globalvars.StatsHistoryStore
import com.dokeraj.androtainer.util.KontainerListOrganizer
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.dokeraj.androtainer.viewmodels.DockerListerViewModel
import com.dokeraj.androtainer.viewmodels.MainStateEvent
import dagger.hilt.android.AndroidEntryPoint
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.linkify.LinkifyPlugin
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

@AndroidEntryPoint
class DockerListerFragment : Fragment(R.layout.fragment_docker_lister) {
    private var _binding: FragmentDockerListerBinding? = null
    private val binding get() = _binding!!
    private val args: DockerListerFragmentArgs by navArgs()
    private var lastTimePressed: Long = 0L
    private val intervalToastTime = 1200

    private var allContainers: List<Kontainer> = emptyList()
    private var latestStatsById: Map<String, KontainerStats> = emptyMap()
    private var currentSearchTerm: String? = null

    /** lowercased names of containers with a configured threshold alert */
    private var alertNames: Set<String> = emptySet()

    /**
     * Trend data for the card backgrounds.
     *
     * Recorded here, not only on the details screen: the list is where stats
     * are fetched for every container at once, so it is the only place a
     * history can accumulate for all of them.
     */
    private var statsHistory: Map<String, com.dokeraj.androtainer.models.StatsSeries> = emptyMap()
    private var listAdapter: DockerContainerAdapter? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        _binding = FragmentDockerListerBinding.bind(view)

        /** how to instantiate a viewModel object*/
        val model: DockerListerViewModel =
            ViewModelProvider(requireActivity()).get(DockerListerViewModel::class.java)

        val globActivity: MainActiviy = (activity as MainActiviy?)!!
        val globalVars: GlobalApp = (globActivity.application as GlobalApp)

        binding.tvContainerListerEndpointName.text = globalVars.currentUser!!.currentEndpoint.name

        setDrawerInfo(globalVars)

        val hamburgerMenu = ActionBarDrawerToggle(activity,
            binding.drawerLister,
            binding.toolbarMenu,
            R.string.navigation_drawer_open,
            R.string.navigation_drawer_close)

        hamburgerMenu.drawerArrowDrawable.color =
            ContextCompat.getColor(requireContext(), R.color.md_theme_onSurface)
        binding.drawerLister.addDrawerListener(hamburgerMenu)
        hamburgerMenu.syncState()

        if (globActivity.getIsLoginToDockerLister()) {
            globActivity.setIsLoginToDockerLister(false)
            model.setStateEvent(MainStateEvent.InitializeView(args.dContainers.containers))
        }

        alertNames = readAlertNames()

        val recyclerAdapter =
            DockerContainerAdapter(
                globalVars.currentUser!!.serverUrl,
                globalVars.currentUser!!.jwt!!,
                globalVars.currentUser!!.isUsingApiKey,
                globalVars.currentUser!!.currentEndpoint.id,
                globalVars,
                requireContext(), this, model)
        binding.recyclerView.adapter = recyclerAdapter
        listAdapter = recyclerAdapter
        recyclerAdapter.updateAlerts(alertNames)
        statsHistory = StatsHistoryStore.read(requireContext())
        recyclerAdapter.updateHistory(statsHistory, chartsEnabled())
        binding.recyclerView.layoutManager = LinearLayoutManager(activity)
        binding.recyclerView.setHasFixedSize(true)

        binding.rvDockerEndpoints.adapter = DockerEndpointAdapter(globalVars.currentUser!!.listOfEndpoints,
            globalVars, requireContext(), globActivity, binding.drawerLister, model, recyclerAdapter, this)
        binding.rvDockerEndpoints.layoutManager = LinearLayoutManager(activity)
        binding.rvDockerEndpoints.setHasFixedSize(true)

        binding.btnLogout.setOnClickListener {
            logout(globActivity)
        }

        binding.btnAbout.setOnClickListener {
            if (binding.tvAboutInfo.isVisible) {
                binding.tvAboutInfo.visibility = View.GONE
                binding.btnHiddenFeatures.visibility = View.GONE
            } else {
                binding.tvAboutInfo.visibility = View.VISIBLE
                binding.btnHiddenFeatures.visibility = View.VISIBLE
            }
        }

        // initialize the filter chips + sort button from persisted settings
        initFilters(globActivity, globalVars, recyclerAdapter)
        initSortButton(globActivity, globalVars, recyclerAdapter)

        binding.btnHiddenFeatures.setOnClickListener {
            val dialog = ShowHiddenFeaturesDiag()
            dialog.show(parentFragmentManager, "Hidden Explanations")
        }

        binding.btnEndpoints.setOnClickListener {
            if (binding.rvDockerEndpoints.isVisible)
                binding.rvDockerEndpoints.visibility = View.GONE
            else {
                binding.rvDockerEndpoints.visibility = View.VISIBLE
            }
        }

        binding.btnClearFilters.setOnClickListener {
            globActivity.setGlobalAppSettings(
                stateFilters = emptyList(),
                stackFilters = emptyList(),
                alertsOnly = false)
            binding.etSearchTerm.setText("")
            currentSearchTerm = null
            refreshFilterLabels(globalVars)
            submitFiltered(recyclerAdapter)
        }

        binding.btnStacks.setOnClickListener {
            binding.drawerLister.closeDrawer(GravityCompat.START)
            findNavController().navigate(
                DockerListerFragmentDirections.actionDockerListerFragmentToStacksFragment())
        }

        binding.btnSettings.setOnClickListener {
            binding.drawerLister.closeDrawer(GravityCompat.START)
            findNavController().navigate(
                DockerListerFragmentDirections.actionDockerListerFragmentToSettingsFragment())
        }

        binding.btnAlertsOverview.setOnClickListener {
            binding.drawerLister.closeDrawer(GravityCompat.START)
            findNavController().navigate(
                DockerListerFragmentDirections
                    .actionDockerListerFragmentToAlertsOverviewFragment())
        }

        binding.btnManageUsers.setOnClickListener {
            val action =
                DockerListerFragmentDirections.actionDockerListerFragmentToUsersListerFragment()
            findNavController().navigate(action)
        }

        binding.swiperLayout.setOnRefreshListener {
            callSwiperLogic(model, globActivity, globalVars, recyclerAdapter)
        }

        binding.etSearchTerm.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {}

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (s.toString() == "")
                    filterContainersByTerm(recyclerAdapter, null)
                else
                    filterContainersByTerm(recyclerAdapter, s.toString().lowercase(Locale.getDefault()))
            }
        })

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, true) {
            // hijack the back button press and don't allow going back to login page (only close the drawer)
            if (binding.drawerLister.isDrawerOpen(GravityCompat.START))
                binding.drawerLister.closeDrawer(GravityCompat.START)
            else {
                if (lastTimePressed < System.currentTimeMillis() - intervalToastTime) {
                    globActivity.showGenericSnack(requireContext(),
                        requireView(),
                        "Press back again to close the app",
                        R.color.md_theme_primary,
                        R.color.md_theme_background, intervalToastTime)
                    lastTimePressed = System.currentTimeMillis()
                } else
                    globActivity.moveTaskToBack(true)
            }
        }

        subscribeObservers(model, recyclerAdapter, globActivity)

        // Keep sampling while the list is visible. Stats were previously fetched
        // only on a list load, which is one sample per screen open - and the card
        // trend needs two samples in distinct StatsHistoryStore slots before it
        // will draw. That is why the charts never appeared with the setting on.
        // The details screen already polls for exactly this reason.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    delay(STATS_POLL_MS)
                    callGetLiveStats(model)
                }
            }
        }
    }

    private fun subscribeObservers(
        dataViewModel: DockerListerViewModel,
        recyclerAdapter: DockerContainerAdapter,
        mainActivity: MainActiviy,
    ) {
        dataViewModel.dataState.observe(viewLifecycleOwner, { ds ->
            when (ds) {
                is DataState.Success<List<Kontainer>> -> {
                    allContainers = ds.data
                    submitFiltered(recyclerAdapter)
                    binding.swiperLayout.isRefreshing = false
                    setContainerStats(ds.data)
                    callGetLiveStats(dataViewModel)
                }
                is DataState.Error -> {
                    binding.swiperLayout.isRefreshing = false
                    logout(mainActivity, "Issue with Portainer! Please login again.")
                }
                is DataState.Loading -> {
                    binding.swiperLayout.isRefreshing = true
                    setContainerStats(listOf(), true)
                }
                /** below these is the logic for handling the idividual cards*/
                is DataState.CardLoading -> {
                    allContainers = ds.data
                    submitFiltered(recyclerAdapter)
                    setContainerStats(listOf(), true)
                }
                is DataState.CardSuccess -> {
                    allContainers = ds.data
                    binding.swiperLayout.isRefreshing = false
                    submitFiltered(recyclerAdapter)
                    setContainerStats(ds.data)
                }
                is DataState.CardError -> {
                    allContainers = ds.data
                    submitFiltered(recyclerAdapter)
                    setContainerStats(ds.data)
                }

                else -> {}
            }
        })

        // live CPU/MEM per card — separate stream, so no interplay with dataState
        dataViewModel.statsState.observe(viewLifecycleOwner, { stats ->
            latestStatsById = stats ?: emptyMap()
            recyclerAdapter.updateStats(latestStatsById)
        })

        /**
         * Once per sweep, not once per container.
         *
         * This all used to hang off the per-container observer, so a sweep of 40
         * containers ran it 40 times: 40 Gson round-trips of the whole history
         * blob on the main thread, 40 full-list rebinds, and — when sorted by
         * CPU or memory — 40 re-sorts, which visibly shuffled the cards for as
         * long as the sweep lasted.
         */
        dataViewModel.statsSweepDone.observe(viewLifecycleOwner, { sampledIds ->
            // Only what this sweep actually read. Readings carried over from an
            // earlier sweep are fine to keep on the cards, but recording them
            // again would draw a trend across a span nothing was sampled in.
            val fresh = latestStatsById.filterKeys { it in (sampledIds ?: emptySet()) }
            if (fresh.isNotEmpty()) {
                StatsHistoryStore.record(requireContext(),
                    fresh.mapValues { (_, s) -> s.cpuPct to s.memUsedMib })
                statsHistory = StatsHistoryStore.read(requireContext())
                recyclerAdapter.updateHistory(statsHistory, chartsEnabled())
            }

            val sortField = ((activity as MainActiviy).application as GlobalApp)
                .appSettings?.sortField
            if (sortField == KontainerSortField.CPU || sortField == KontainerSortField.MEMORY) {
                submitSortedAtTop(recyclerAdapter)
            }
        })
    }

    /** batch-fetch one stats sample per running container after each list load */
    private fun callGetLiveStats(dataViewModel: DockerListerViewModel) {
        val globalVars: GlobalApp = ((activity as MainActiviy?)!!.application as GlobalApp)
        val user = globalVars.currentUser ?: return

        val urlTemplate = getString(R.string.getContainerStats)
            .replace("{baseUrl}", user.serverUrl.removeSuffix("/"))
            .replace("{endpointId}", user.currentEndpoint.id.toString())

        dataViewModel.setStateEvent(MainStateEvent.GetStats(jwt = user.jwt,
            urlTemplate = urlTemplate,
            isUsingApiKey = user.isUsingApiKey))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun callGetContainers(
        dataViewModel: DockerListerViewModel,
        url: String,
        jwt: String,
        isUsingApiKey: Boolean,
        endpointId: Int,
    ) {
        val fullUrl =
            getString(R.string.getDockerContainers).replace("{baseUrl}", url.removeSuffix("/"))
                .replace("{endpointId}", endpointId.toString())

        dataViewModel.setStateEvent(MainStateEvent.GetKontejneri(jwt = jwt,
            url = fullUrl,
            isUsingApiKey))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun callSwiperLogic(
        dataViewModel: DockerListerViewModel,
        globActivity: MainActiviy,
        globalVars: GlobalApp,
        recyclerAdapter: DockerContainerAdapter,
    ) {
        if (globActivity.isJwtValid()) {
            // don't refresh if there are any items that are transitioning between states
            val hasTransitioning = allContainers.any { it.state == ContainerStateType.TRANSITIONING }

            if (hasTransitioning)
                binding.swiperLayout.isRefreshing = false
            else {
                callGetContainers(dataViewModel,
                    globalVars.currentUser!!.serverUrl,
                    globalVars.currentUser!!.jwt!!,
                    globalVars.currentUser!!.isUsingApiKey,
                    globalVars.currentUser!!.currentEndpoint.id)
            }
        } else {
            logout(globActivity, logoutMsg = "Session has expired! Please log in again.")
        }
    }

    private fun setDrawerInfo(globalVars: GlobalApp) {
        // set the name of the logged in user and the server url
        binding.listerHeder.tvLoggedUsername.text = globalVars.currentUser!!.username
        binding.listerHeder.tvLoggedUrl.text = globalVars.currentUser!!.serverUrl

        //get version name of app
        val pInfo = requireContext().packageManager.getPackageInfo(requireContext().packageName, 0)
        val appVersion: String? = pInfo.versionName

        // use Markwon to format the text
        val markwon = Markwon.builder(requireContext())
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureTheme(builder: MarkwonTheme.Builder) {
                    builder
                        .codeTextColor(ContextCompat.getColor(requireContext(), R.color.md_theme_primary))
                        .linkColor(ContextCompat.getColor(requireContext(), R.color.md_theme_secondary))
                }
            }).usePlugin(LinkifyPlugin.create(Linkify.EMAIL_ADDRESSES or Linkify.WEB_URLS))
            .build()

        // get the text from the string resources and add the version number
        markwon.setMarkdown(binding.tvAboutInfo, getString(R.string.about_app, appVersion))
    }

    private fun logout(mainActivity: MainActiviy, logoutMsg: String? = null) {
        mainActivity.invalidateJwt()
        mainActivity.setLogoutMsg(logoutMsg)

        val action =
            DockerListerFragmentDirections.actionDockerListerFragmentToHomeFragment()
        findNavController().navigate(action)
    }

    override fun onResume() {
        super.onResume()
        // Alerts are edited on the details screen, so re-read on the way back
        // rather than leaving stale bells on the list.
        val fresh = readAlertNames()
        if (fresh != alertNames) {
            alertNames = fresh
            listAdapter?.updateAlerts(fresh)
            listAdapter?.let { submitFiltered(it) }
        }
        // Picks up a chart toggle changed in Settings while we were away.
        listAdapter?.updateHistory(statsHistory, chartsEnabled())
    }

    private fun chartsEnabled(): Boolean =
        ((activity as MainActiviy).application as GlobalApp).appSettings?.cardCharts ?: true

    private fun readAlertNames(): Set<String> =
        MonitorStore.readThresholds(requireContext())
            .map { it.containerName.lowercase(Locale.getDefault()) }
            .toSet()

    private fun setContainerStats(allContainers: List<Kontainer>, isLoading: Boolean = false) {
        if (isLoading) {
            listOf(
                binding.tvSummaryRunning,
                binding.tvSummaryUnhealthy,
                binding.tvSummaryExited,
                binding.tvSummaryTotal,
            ).forEach { it.text = "—" }
            return
        }

        val running = allContainers.count { it.state == ContainerStateType.RUNNING }
        val unhealthy = allContainers.count { it.health == HealthState.UNHEALTHY }
        val exited = allContainers.count {
            it.state == ContainerStateType.EXITED || it.state == ContainerStateType.ERRORED
        }
        binding.tvSummaryRunning.text = running.toString()
        binding.tvSummaryUnhealthy.text = unhealthy.toString()
        binding.tvSummaryExited.text = exited.toString()
        binding.tvSummaryTotal.text = allContainers.size.toString()
    }

    private fun filterContainersByTerm(
        recyclerAdapter: DockerContainerAdapter,
        searchTerm: String?,
    ) {
        currentSearchTerm = searchTerm
        submitFiltered(recyclerAdapter)
    }

    /**
     * State / Stack / Alerts dropdowns.
     *
     * These replaced four always-visible state chips that just restated the
     * summary card above them. Stack is built from whatever compose projects are
     * actually present, so it stays useful as the container set changes.
     */
    private fun initFilters(
        globActivity: MainActiviy,
        globalVars: GlobalApp,
        recyclerAdapter: DockerContainerAdapter,
    ) {
        refreshFilterLabels(globalVars)

        binding.btnFilterState.setOnClickListener { anchor ->
            val selected = (globalVars.appSettings!!.stateFilters ?: emptyList()).toMutableSet()
            val popup = PopupMenu(
                ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_AndroTainer_PopupMenu),
                anchor)
            KontainerStateFilter.entries.forEachIndexed { i, f ->
                popup.menu.add(0, i, i, stateFilterLabel(f)).apply {
                    isCheckable = true
                    isChecked = f in selected
                }
            }
            popup.setOnMenuItemClickListener { item ->
                val f = KontainerStateFilter.entries[item.itemId]
                if (f in selected) selected.remove(f) else selected.add(f)
                globActivity.setGlobalAppSettings(stateFilters = selected.toList())
                refreshFilterLabels(globalVars)
                submitFiltered(recyclerAdapter)
                item.isChecked = f in selected
                false
            }
            popup.show()
        }

        binding.btnFilterStack.setOnClickListener { anchor ->
            val stacks = KontainerListOrganizer.stacksIn(allContainers)
            val selected = (globalVars.appSettings!!.stackFilters ?: emptyList()).toMutableSet()
            val entries = stacks + KontainerListOrganizer.NO_STACK
            val popup = PopupMenu(
                ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_AndroTainer_PopupMenu),
                anchor)
            entries.forEachIndexed { i, s ->
                val label = if (s == KontainerListOrganizer.NO_STACK)
                    getString(R.string.filter_no_stack) else s
                popup.menu.add(0, i, i, label).apply {
                    isCheckable = true
                    isChecked = s in selected
                }
            }
            popup.setOnMenuItemClickListener { item ->
                val s = entries[item.itemId]
                if (s in selected) selected.remove(s) else selected.add(s)
                globActivity.setGlobalAppSettings(stackFilters = selected.toList())
                refreshFilterLabels(globalVars)
                submitFiltered(recyclerAdapter)
                item.isChecked = s in selected
                false
            }
            popup.show()
        }

        binding.btnFilterAlerts.setOnClickListener {
            val next = !(globalVars.appSettings!!.alertsOnly ?: false)
            globActivity.setGlobalAppSettings(alertsOnly = next)
            refreshFilterLabels(globalVars)
            submitFiltered(recyclerAdapter)
        }
    }

    private fun stateFilterLabel(f: KontainerStateFilter): String = when (f) {
        KontainerStateFilter.RUNNING -> getString(R.string.filter_running)
        KontainerStateFilter.HEALTHY -> getString(R.string.filter_healthy)
        KontainerStateFilter.EXITED -> getString(R.string.filter_exited)
        KontainerStateFilter.CREATED -> getString(R.string.filter_created)
    }

    /** An active filter reads as a selected state, not just a different label. */
    private fun refreshFilterLabels(globalVars: GlobalApp) {
        val s = globalVars.appSettings!!
        val states = s.stateFilters ?: emptyList()
        val stacks = s.stackFilters ?: emptyList()
        val alerts = s.alertsOnly ?: false

        binding.btnFilterState.text =
            if (states.isEmpty()) getString(R.string.filter_state)
            else getString(R.string.filter_state_count, states.size)
        binding.btnFilterStack.text =
            if (stacks.isEmpty()) getString(R.string.filter_stack)
            else getString(R.string.filter_stack_count, stacks.size)

        setFilterButtonActive(binding.btnFilterState, states.isNotEmpty())
        setFilterButtonActive(binding.btnFilterStack, stacks.isNotEmpty())
        setFilterButtonActive(binding.btnFilterAlerts, alerts)
    }

    private fun setFilterButtonActive(button: MaterialButton, active: Boolean) {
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
    private fun initSortButton(
        globActivity: MainActiviy,
        globalVars: GlobalApp,
        recyclerAdapter: DockerContainerAdapter,
    ) {
        updateSortButtonLabel(globalVars)
        binding.btnSort.setOnClickListener { anchor ->
            val popupContext = ContextThemeWrapper(
                requireContext(),
                R.style.ThemeOverlay_AndroTainer_PopupMenu,
            )
            val popup = PopupMenu(popupContext, anchor)
            popup.menuInflater.inflate(R.menu.menu_sort, popup.menu)

            val currentField = globalVars.appSettings!!.sortField ?: KontainerSortField.NAME
            val currentAsc = globalVars.appSettings!!.sortAscending ?: true
            val arrow = if (currentAsc) "▲" else "▼"
            val itemByField = mapOf(
                KontainerSortField.NAME to popup.menu.findItem(R.id.sortByName),
                KontainerSortField.UPTIME to popup.menu.findItem(R.id.sortByUptime),
                KontainerSortField.CREATED to popup.menu.findItem(R.id.sortByCreated),
                KontainerSortField.CPU to popup.menu.findItem(R.id.sortByCpu),
                KontainerSortField.MEMORY to popup.menu.findItem(R.id.sortByMemory),
            )
            itemByField[currentField]?.let { it.title = "${it.title} $arrow" }

            popup.setOnMenuItemClickListener { item ->
                val pickedField = when (item.itemId) {
                    R.id.sortByName -> KontainerSortField.NAME
                    R.id.sortByUptime -> KontainerSortField.UPTIME
                    R.id.sortByCreated -> KontainerSortField.CREATED
                    R.id.sortByCpu -> KontainerSortField.CPU
                    R.id.sortByMemory -> KontainerSortField.MEMORY
                    else -> return@setOnMenuItemClickListener false
                }
                val newAscending = if (pickedField == currentField) {
                    !currentAsc // re-tap toggles direction
                } else {
                    pickedField == KontainerSortField.NAME // NAME starts asc, others desc
                }
                globActivity.setGlobalAppSettings(sortField = pickedField,
                    sortAscending = newAscending)
                updateSortButtonLabel(globalVars, pickedField, newAscending)
                submitSortedAtTop(recyclerAdapter)
                true
            }
            popup.show()
        }
    }

    /**
     * Live metric sorts describe "what is hottest now", so position zero is the
     * stable viewport anchor. RecyclerView otherwise preserves the previously
     * visible item's identity while DiffUtil moves it, which hides newly-hotter
     * containers above the fold.
     *
     * The short opacity reveal is an M3 in-place transition. Item moves remain
     * owned by RecyclerView; adding another spatial animation here would make a
     * refresh fight the list animator.
     */
    private fun submitSortedAtTop(recyclerAdapter: DockerContainerAdapter) {
        val previousOrder = recyclerAdapter.currentList.map(Kontainer::id)
        val nextOrder = getFilteredList().map(Kontainer::id)
        val orderChanged = previousOrder.isNotEmpty() && previousOrder != nextOrder

        submitFiltered(recyclerAdapter) {
            val recyclerView = _binding?.recyclerView ?: return@submitFiltered
            (recyclerView.layoutManager as? LinearLayoutManager)
                ?.scrollToPositionWithOffset(0, 0)

            if (orderChanged && ValueAnimator.areAnimatorsEnabled()) {
                recyclerView.animate().cancel()
                recyclerView.alpha = 0f
                recyclerView.animate()
                    .alpha(1f)
                    .setDuration(M3_LIST_REVEAL_DURATION_MS)
                    .setInterpolator(AnimationUtils.loadInterpolator(
                        recyclerView.context,
                        com.google.android.material.R.interpolator
                            .m3_sys_motion_easing_standard_decelerate))
                    .start()
            }
        }
    }

    private fun updateSortButtonLabel(
        globalVars: GlobalApp,
        field: KontainerSortField = globalVars.appSettings!!.sortField ?: KontainerSortField.NAME,
        ascending: Boolean = globalVars.appSettings!!.sortAscending ?: true,
    ) {
        val fieldLabel = getString(when (field) {
            KontainerSortField.NAME -> R.string.sort_short_name
            KontainerSortField.UPTIME -> R.string.sort_short_uptime
            KontainerSortField.CREATED -> R.string.sort_short_created
            KontainerSortField.CPU -> R.string.sort_short_cpu
            KontainerSortField.MEMORY -> R.string.sort_short_memory
        })
        binding.btnSort.text = getString(
            R.string.sort_button_label,
            fieldLabel,
            if (ascending) "↑" else "↓",
        )
    }

    /**
     * Submit the filtered list and keep the empty state honest.
     *
     * Filters persist across launches, so a stale one can hide everything with
     * no explanation - this names which filters are responsible and offers to
     * clear them.
     */
    private fun submitFiltered(
        recyclerAdapter: DockerContainerAdapter,
        onCommitted: (() -> Unit)? = null,
    ) {
        val list = getFilteredList()
        if (onCommitted != null) recyclerAdapter.submitList(list, onCommitted)
        else recyclerAdapter.submitList(list)

        val globalVars = ((activity as MainActiviy).application as GlobalApp)
        val s = globalVars.appSettings
        val active = buildList {
            if (!(s?.stateFilters).isNullOrEmpty()) add(getString(R.string.filter_desc_state))
            if (!(s?.stackFilters).isNullOrEmpty()) add(getString(R.string.filter_desc_stack))
            if (s?.alertsOnly == true) add(getString(R.string.filter_desc_alerts))
            if (!currentSearchTerm.isNullOrBlank()) add(getString(R.string.filter_desc_search))
        }

        val showEmpty = list.isEmpty() && allContainers.isNotEmpty() && active.isNotEmpty()
        binding.llEmptyFiltered.visibility = if (showEmpty) View.VISIBLE else View.GONE
        // The RecyclerView is match_parent, so the empty state has to take its
        // place rather than sit under it.
        binding.recyclerView.visibility = if (showEmpty) View.GONE else View.VISIBLE
        if (showEmpty) {
            binding.tvEmptyFilteredBody.text =
                getString(R.string.list_empty_body, active.joinToString(" + "))
        }
    }

    private fun getFilteredList(): List<Kontainer> {
        val globActivity: MainActiviy = (activity as MainActiviy?)!!
        val globalVars: GlobalApp = (globActivity.application as GlobalApp)
        val settings = globalVars.appSettings!!

        val filtered = KontainerListOrganizer.filter(
            allContainers,
            (settings.stateFilters ?: emptyList()).toSet(),
            currentSearchTerm,
            stacks = (settings.stackFilters ?: emptyList()).toSet(),
            alertsOnly = settings.alertsOnly ?: false,
            alertNames = alertNames)

        return KontainerListOrganizer.sort(
            filtered,
            settings.sortField ?: KontainerSortField.NAME,
            settings.sortAscending ?: true,
            latestStatsById,
        )
    }

    private companion object {
        /** M3 short-3: small, local content reveal. */
        const val M3_LIST_REVEAL_DURATION_MS = 150L

        /**
         * Also the window CPU is averaged over, since each sweep measures
         * against the previous sweep's counters rather than the ~1s window the
         * daemon samples internally.
         *
         * Two polls now land in one StatsHistoryStore.SLOT_SECONDS slot and the
         * newer overwrites the older, so the card trends keep their 30s
         * resolution while the live figures update twice as often.
         */
        const val STATS_POLL_MS = 15_000L
    }
}
