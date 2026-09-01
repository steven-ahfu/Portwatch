package com.dokeraj.androtainer

import android.os.Bundle
import android.view.View
import androidx.activity.addCallback
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dokeraj.androtainer.adapter.LoggingAdapter
import com.dokeraj.androtainer.databinding.FragmentLoggingBinding
import com.dokeraj.androtainer.globalvars.GlobalApp
import com.dokeraj.androtainer.interfaces.ApiInterface
import com.dokeraj.androtainer.interfaces.ApiInterfaceApiKey
import com.dokeraj.androtainer.models.LogItem
import com.dokeraj.androtainer.network.RetrofitInstance
import com.dokeraj.androtainer.util.LogCursor
import com.dokeraj.androtainer.util.LogTimer
import dagger.hilt.android.AndroidEntryPoint
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Response
import java.io.Reader
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter


@AndroidEntryPoint
class DockerLogging : Fragment(R.layout.fragment_logging) {
    private val logAdapter = LoggingAdapter()

    /*
     * Incremental fetch state.
     *
     * The viewer used to re-download the entire tail (up to 5000 lines) every
     * few seconds. Docker's `since` lets it ask only for what arrived since the
     * newest line it already holds.
     *
     * The cursor is the newest line's OWN timestamp rather than the client
     * clock, so it cannot drift against the daemon. `since` is inclusive at
     * second granularity, so lines sharing that second come back again and are
     * dropped by [overlapKeys].
     */
    /** Docker treats tail=0 as everything inside the `since` window. */
    private val allSinceCursor = 0

    private var sinceEpochSec: Long = 0L
    private var overlapKeys: Set<String> = emptySet()
    private var accumulated: List<LogItem> = emptyList()
    private val timer = LogTimer()

    private var _binding: FragmentLoggingBinding? = null
    private val binding get() = _binding!!
    private val args: DockerLoggingArgs by navArgs()
    private val linesOfLog = listOf(1000, 5000, 100)
    private val autoRefreshIntervals = listOf(3000, 6000, 12000)
    private val eEgg = listOf("Y U Do Dis!?",
        "There is no hidden functionality here!",
        "Stop clicking me!",
        "Aren't you a nosy snowflake :)",
        "I'm warning you!")
    val dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val globActivity: MainActiviy = (activity as MainActiviy?)!!
        val globalVars: GlobalApp = (globActivity.application as GlobalApp)

        _binding = FragmentLoggingBinding.bind(view)

        binding.rvLogging.layoutManager = LinearLayoutManager(activity)
        binding.rvLogging.adapter = logAdapter
        binding.rvLogging.setHasFixedSize(true)
        binding.rvLogging.itemAnimator = null

        binding.tbContainerLogging.navigationIcon =
            ContextCompat.getDrawable(requireActivity(), R.drawable.ic_back)

        binding.tvContainerLoggingTitle.text = getString(R.string.container_logs_title, args.containerName)
        binding.tvLoggingEndpointName.text = globalVars.currentUser!!.currentEndpoint.name

        val contId = args.containerId
        val baseUrl = globalVars.currentUser!!.serverUrl
        val token: String = globalVars.currentUser!!.jwt!!
        val endpointId: Int = globalVars.currentUser!!.currentEndpoint.id
        val isUsingApiKey: Boolean = globalVars.currentUser!!.isUsingApiKey

        // pull from global var and setup the chips state
        initChipsState(globalVars)

        binding.srlLogging.isEnabled = true
        binding.srlLogging.isRefreshing = true


        if (binding.chpAutoRefresh.isChecked) {
            timer.startTimer(this, baseUrl, endpointId, contId, token, globalVars, isUsingApiKey, binding.chpTimestamp.isChecked)
        } else {
            getLogFromRetro(baseUrl,
                contId,
                token,
                endpointId,
                globalVars.logSettings?.linesCount ?: 1000,
                binding.chpTimestamp.isChecked,
                isUsingApiKey
            )
        }

        binding.srlLogging.setOnRefreshListener {
            if (!binding.chpAutoRefresh.isChecked) {
                // Pull-to-refresh means "reload", so drop the cursor.
                resetLogCursor()
                getLogFromRetro(baseUrl,
                    contId,
                    token,
                    endpointId,
                    globalVars.logSettings?.linesCount ?: 1000,
                    binding.chpTimestamp.isChecked,
                    isUsingApiKey)
            }
        }

        binding.chpAutoRefresh.setOnClickListener {
            globActivity.setGlobalLoggingSettings(binding.chpAutoRefresh.isChecked,
                binding.chpTimestamp.isChecked,
                null,
                null
            )

            if (binding.chpAutoRefresh.isChecked) {
                binding.srlLogging.isEnabled = false
                timer.startTimer(this, baseUrl, endpointId, contId, token, globalVars, isUsingApiKey, binding.chpTimestamp.isChecked)
            } else {
                binding.srlLogging.isEnabled = true
                timer.cancelTimer()
            }
        }

        binding.chpAutoRefresh.setOnLongClickListener {
            // disable the auto refresh so next time when you turn it on - it will pull the correct auto refresh interval
            binding.chpAutoRefresh.isChecked = false
            binding.srlLogging.isEnabled = true
            timer.cancelTimer()

            val currentAutoRefreshInt: Long = globalVars.logSettings?.autoRefreshInterval ?: 6000L
            val nextArInterval =
                getNextListItem(currentAutoRefreshInt.toInt(), autoRefreshIntervals)
            globActivity.setGlobalLoggingSettings(binding.chpAutoRefresh.isChecked,
                binding.chpTimestamp.isChecked,
                null,
                nextArInterval.toLong()
            )

            globActivity.showGenericSnack(requireContext(),
                requireView(),
                "Auto refresh interval: ${nextArInterval / 1000} seconds",
                R.color.md_theme_primary,
                R.color.md_theme_background)

            true
        }

        binding.chpTimestamp.setOnClickListener {
            globActivity.setGlobalLoggingSettings(binding.chpAutoRefresh.isChecked,
                binding.chpTimestamp.isChecked,
                null,
                null
            )
            // Display-only change: re-render what is held rather than refetch.
            reRenderTimestamps()
        }

        binding.chpLinesCount.setOnClickListener {
            val currentLinesCount = globalVars.logSettings?.linesCount ?: 1000
            val nextLineCount = getNextListItem(currentLinesCount, linesOfLog)
            globActivity.setGlobalLoggingSettings(binding.chpAutoRefresh.isChecked,
                binding.chpTimestamp.isChecked,
                nextLineCount,
                null
            )
            binding.chpLinesCount.text = resources.getQuantityString(R.plurals.lines_count, nextLineCount, nextLineCount)
            // A different window size needs a full tail, not an incremental top-up.
            resetLogCursor()
        }

        binding.tbContainerLogging.setNavigationOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }

        binding.chpLinesCount.setOnLongClickListener {
            val index = (eEgg.indices).random()

            globActivity.showGenericSnack(requireContext(),
                requireView(),
                eEgg[index],
                R.color.status_unhealthy,
                R.color.md_theme_background)
            true
        }

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, true) {
            if (!binding.srlLogging.isRefreshing) {
                timer.cancelTimer()
                findNavController().popBackStack()
            } else
                globActivity.showGenericSnack(requireContext(),
                    requireView(),
                    "Please wait until the logging request is finished..",
                    R.color.md_theme_surfaceContainerHigh,
                    R.color.md_theme_primary)
        }
    }

    fun getLogFromRetro(
        baseUrl: String,
        containerId: String,
        jwt: String,
        endpointId: Int,
        numOfRows: Int,
        useTimestamp: Boolean,
        isUsingApiKey: Boolean,
    ) {
        fun readFromStream(
            body: ResponseBody?,
        ) {
            if (body != null) {
                val regexANSI = "\u001B\\[[;\\d]*m".toRegex()
                val regNoPrintable = "\\p{C}".toRegex()

                val charReader: Reader = body.charStream()

                val incoming: List<LogItem> = charReader.readLines().mapNotNull { x ->
                    val noANSI = regexANSI.replace(x, "")
                    val noPrintable = regNoPrintable.replace(noANSI, "")
                    // leading byte is the multiplexed stream header remnant
                    val fixedLine = noPrintable.drop(1)
                    if (fixedLine.isBlank()) return@mapNotNull null
                    parseLine(fixedLine)
                }

                charReader.close()

                // `since` re-delivers whatever shares the cursor second.
                val fresh = incoming.filterNot { it.raw in overlapKeys }
                val merged = (accumulated + fresh).takeLast(numOfRows)

                if (fresh.isNotEmpty()) {
                    val newest = merged.maxOf { it.epochSec }
                    if (newest > 0L) {
                        sinceEpochSec = newest
                        overlapKeys = merged.filter { it.epochSec == newest }
                            .map { it.raw }.toSet()
                    }
                }
                accumulated = merged
                val logItems = merged

                /*
                 * Only stick to the bottom when the user is already there.
                 * Previously every poll rebuilt the adapter and force-scrolled to
                 * the last line, so scrolling up during auto-refresh was
                 * impossible - the view yanked back within seconds.
                 */
                val wasAtBottom = isScrolledToBottom()
                logAdapter.submitList(logItems) {
                    if (wasAtBottom && logItems.isNotEmpty()) {
                        binding.rvLogging.scrollToPosition(logItems.size - 1)
                    }
                }

                binding.srlLogging.isRefreshing = false
                if (binding.chpAutoRefresh.isChecked)
                    binding.srlLogging.isEnabled = false

                toggleErrorTextView(
                    false,
                    null)
            } else {
                binding.srlLogging.isRefreshing = false
                toggleErrorTextView(
                    true,
                    "ERROR: Cannot read log data!")
            }
        }

        val fullPath =
            getString(R.string.getLog)
                .replace("{baseUrl}", baseUrl.removeSuffix("/"))
                .replace("{containerId}", containerId)
                .replace("{endpointId}", endpointId.toString())

        val callback = object : retrofit2.Callback<ResponseBody> {
                override fun onResponse(
                    call: Call<ResponseBody>,
                    response: Response<ResponseBody>,
                ) {
                    if (response.code() == 200) {
                        readFromStream(response.body())
                    } else {
                        binding.srlLogging.isRefreshing = false
                        toggleErrorTextView(
                            true,
                            "ERROR: Response code: ${response.code()}; ${
                                response.errorBody()?.string()
                            }")
                    }
                }

                override fun onFailure(call: Call<ResponseBody>, t: Throwable) {
                    binding.srlLogging.isRefreshing = false
                    toggleErrorTextView(
                        true,
                        "ERROR failure: ${t.message}")
                }
            }

        /*
         * timestamps is always 1, regardless of the chip. The prefix is what
         * makes a server-side cursor possible; whether the user sees it is a
         * display decision made in parseLine().
         *
         * On the first load ask for the tail; after that ask only for what is
         * new. A chatty container polled every 3s drops from re-sending its
         * whole tail to sending the handful of lines actually produced.
         */
        val since = sinceEpochSec.toInt()
        val tail = if (sinceEpochSec == 0L) numOfRows else allSinceCursor

        if (isUsingApiKey) {
            RetrofitInstance.retrofitInstance!!
                .create(ApiInterfaceApiKey::class.java)
                .getLog(fullPath, jwt, since, 1, 1, tail, 1)
                .enqueue(callback)
        } else {
            RetrofitInstance.retrofitInstance!!
                .create(ApiInterface::class.java)
                .getLog(fullPath, "Bearer $jwt", since, 1, 1, tail, 1)
                .enqueue(callback)
        }
    }

    private fun initChipsState(
        globalVars: GlobalApp,
    ) {
        globalVars.logSettings?.let {
            binding.chpAutoRefresh.isChecked = it.autoRefresh
            binding.chpTimestamp.isChecked = it.timestamp
            binding.chpLinesCount.text = resources.getQuantityString(R.plurals.lines_count, it.linesCount, it.linesCount)
        }
    }

    private fun getNextListItem(selectedItem: Int, listOfItems: List<Int>): Int {
        val indexOfCurrent = listOfItems.indexOf(selectedItem)
        val indexOfNext = (indexOfCurrent + 1) % listOfItems.size
        return listOfItems[indexOfNext]
    }

    /**
     * Split a Docker log line into its timestamp and message.
     *
     * Splits on the first space rather than taking a fixed 30 characters:
     * Docker emits RFC3339Nano and trims trailing zeros, so the prefix is not a
     * fixed width and the old take(30) sliced into the message.
     */
    private fun parseLine(fixedLine: String): LogItem =
        LogCursor.parse(fixedLine, binding.chpTimestamp.isChecked) { dtf.format(it) }

    /** Re-render held lines after the timestamp chip flips, without refetching. */
    private fun reRenderTimestamps() {
        if (accumulated.isEmpty()) return
        accumulated = accumulated.map { item ->
            if (item.epochSec == 0L) item else parseLine(item.raw)
        }
        logAdapter.submitList(accumulated)
    }

    /** Forget the cursor so the next fetch pulls a full tail again. */
    private fun resetLogCursor() {
        sinceEpochSec = 0L
        overlapKeys = emptySet()
        accumulated = emptyList()
    }

    /** Within one row of the end counts as "at the bottom". */
    private fun isScrolledToBottom(): Boolean {
        val lm = binding.rvLogging.layoutManager as? LinearLayoutManager ?: return true
        val last = lm.findLastVisibleItemPosition()
        return last == RecyclerView.NO_POSITION || last >= logAdapter.itemCount - 2
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // LogTimer holds this fragment and pokes binding from a coroutine, so it
        // must not outlive the view.
        timer.cancelTimer()
        binding.rvLogging.adapter = null
        _binding = null
    }

    private fun toggleErrorTextView(
        show: Boolean,
        errorMsg: String?,
    ) {
        if (show) {
            errorMsg?.let {
                binding.tvLogError.text = it
            }
            binding.tvLogError.visibility = View.VISIBLE
            binding.rvLogging.visibility = View.GONE
        } else {
            binding.tvLogError.visibility = View.GONE
            binding.rvLogging.visibility = View.VISIBLE
        }
    }
}
