package com.gpstv.player.ui

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.gpstv.player.BuildConfig
import com.gpstv.player.R
import com.gpstv.player.data.model.Category
import com.gpstv.player.data.model.Channel
import com.gpstv.player.data.repository.PlaylistRepository
import com.gpstv.player.databinding.ActivityMainBinding
import com.gpstv.player.network.HttpClientProvider
import com.gpstv.player.ui.adapter.CategoryAdapter
import com.gpstv.player.ui.adapter.ChannelAdapter
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: PlaylistRepository
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var player: ExoPlayer? = null
    private var allChannels: List<Channel> = emptyList()
    private var categories: List<Category> = emptyList()
    private var filteredChannels: List<Channel> = emptyList()
    private var selectedCategoryId: String = Category.ID_ALL
    private var currentChannel: Channel? = null
    private var lastBackPressedMs: Long = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val hideOsdRunnable = Runnable { hideOsd() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        hideSystemBars()
        repository = PlaylistRepository(this)

        setupRecyclerViews()
        setupClickListeners()
        setupBackHandler()
        initPlayer()

        loadPlaylist(forceRefresh = false)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun setupRecyclerViews() {
        categoryAdapter = CategoryAdapter { category ->
            selectedCategoryId = category.id
            applyCategoryFilter(category.id, category.title)
        }
        binding.rvCategories.layoutManager = LinearLayoutManager(this)
        binding.rvCategories.adapter = categoryAdapter

        channelAdapter = ChannelAdapter { channel ->
            closeDrawer()
            playChannel(channel)
        }
        binding.rvChannels.layoutManager = LinearLayoutManager(this)
        binding.rvChannels.adapter = channelAdapter
    }

    private fun setupClickListeners() {
        binding.playerView.setOnClickListener {
            if (isDrawerOpen()) {
                closeDrawer()
            } else if (binding.osdOverlay.visibility == View.VISIBLE) {
                hideOsd()
            } else {
                showOsd(autoHide = true)
            }
        }

        binding.drawerBackdrop.setOnClickListener { closeDrawer() }
        binding.btnOpenDrawer.setOnClickListener {
            hideOsd()
            openDrawer()
        }
        binding.btnRefreshPlaylist.setOnClickListener {
            loadPlaylist(forceRefresh = true)
        }
        binding.btnPrevChannel.setOnClickListener { switchChannelByOffset(-1) }
        binding.btnNextChannel.setOnClickListener { switchChannelByOffset(1) }
        binding.btnPlayPause.setOnClickListener { togglePlayPause() }

        binding.btnRetry.setOnClickListener {
            val ch = currentChannel
            if (allChannels.isEmpty() || ch == null) {
                loadPlaylist(forceRefresh = true)
            } else {
                playChannel(ch)
            }
        }
        binding.btnNextOnError.setOnClickListener {
            if (allChannels.isNotEmpty()) {
                switchChannelByOffset(1)
            } else {
                loadPlaylist(forceRefresh = true)
            }
        }
        binding.btnListOnError.setOnClickListener {
            hideError()
            openDrawer()
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isDrawerOpen() -> closeDrawer()
                    binding.osdOverlay.visibility == View.VISIBLE -> hideOsd()
                    else -> {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressedMs < 2000L) {
                            finish()
                        } else {
                            lastBackPressedMs = now
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.exit_prompt),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        })
    }

    @OptIn(UnstableApi::class)
    private fun initPlayer() {
        val dataSourceFactory = OkHttpDataSource.Factory(HttpClientProvider.client)
            .setUserAgent(BuildConfig.APP_USER_AGENT)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .also { exo ->
                binding.playerView.player = exo
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        when (playbackState) {
                            Player.STATE_BUFFERING -> {
                                if (currentChannel != null) {
                                    showLoading(getString(R.string.loading_stream))
                                }
                            }
                            Player.STATE_READY -> {
                                hideLoading()
                                hideError()
                                updatePlayPauseUi()
                            }
                            Player.STATE_ENDED -> {
                                hideLoading()
                                updatePlayPauseUi()
                            }
                            Player.STATE_IDLE -> {
                                hideLoading()
                            }
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        updatePlayPauseUi()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        hideLoading()
                        val detail = error.localizedMessage ?: "Kesalahan pemutaran"
                        showError(
                            title = getString(R.string.error_title),
                            message = "${currentChannel?.name ?: "Saluran"}: $detail"
                        )
                    }
                })
            }
    }

    private fun loadPlaylist(forceRefresh: Boolean) {
        showLoading(getString(R.string.loading_playlist))
        hideError()

        lifecycleScope.launch {
            when (val result = repository.loadChannels(forceRefresh = forceRefresh)) {
                is PlaylistRepository.LoadResult.Success -> {
                    hideLoading()
                    allChannels = result.channels
                    categories = repository.buildCategories(allChannels)

                    if (categories.none { it.id == selectedCategoryId }) {
                        selectedCategoryId = Category.ID_ALL
                    }
                    categoryAdapter.submitList(categories, selectedCategoryId)

                    val selectedCatTitle =
                        categories.firstOrNull { it.id == selectedCategoryId }?.title ?: "SEMUA"
                    applyCategoryFilter(selectedCategoryId, selectedCatTitle)

                    binding.tvDrawerMeta.text = if (result.fromCache) {
                        "${allChannels.size} saluran (cache lokal)"
                    } else {
                        "${allChannels.size} saluran tersedia"
                    }

                    result.notice?.let {
                        Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show()
                    }

                    if (currentChannel == null) {
                        val lastId = repository.getLastChannelId()
                        val initial = allChannels.firstOrNull { it.id == lastId }
                            ?: allChannels.firstOrNull()
                        if (initial != null) {
                            playChannel(initial)
                        }
                    } else {
                        // Tetap pertahankan saluran aktif jika sedang refresh
                        channelAdapter.setActiveChannel(currentChannel?.id)
                    }
                }

                is PlaylistRepository.LoadResult.Error -> {
                    hideLoading()
                    binding.tvDrawerMeta.text = "Playlist tidak tersedia"
                    showError(
                        title = getString(R.string.error_playlist_title),
                        message = result.message
                    )
                }
            }
        }
    }

    private fun applyCategoryFilter(categoryId: String, categoryTitle: String) {
        filteredChannels = if (categoryId == Category.ID_ALL) {
            allChannels
        } else {
            allChannels.filter { it.group == categoryId }
        }
        binding.tvSelectedCategoryTitle.text = "$categoryTitle (${filteredChannels.size})"
        channelAdapter.submitList(filteredChannels, currentChannel?.id)
        binding.tvEmptyChannels.visibility =
            if (filteredChannels.isEmpty()) View.VISIBLE else View.GONE
    }

    @OptIn(UnstableApi::class)
    private fun playChannel(channel: Channel) {
        currentChannel = channel
        repository.saveLastChannelId(channel.id)
        channelAdapter.setActiveChannel(channel.id)

        hideError()
        showLoading(getString(R.string.loading_stream))
        updateOsdInfo(channel)
        showOsd(autoHide = true)

        val headers = mutableMapOf<String, String>()
        channel.referer?.let { headers["Referer"] = it }
        channel.origin?.let { headers["Origin"] = it }
        channel.cookie?.let { headers["Cookie"] = it }

        val ua = channel.userAgent?.takeIf { it.isNotBlank() } ?: BuildConfig.APP_USER_AGENT
        val dataSourceFactory = OkHttpDataSource.Factory(HttpClientProvider.client)
            .setUserAgent(ua)
            .apply {
                if (headers.isNotEmpty()) {
                    setDefaultRequestProperties(headers)
                }
            }

        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        val uri = Uri.parse(channel.streamUrl)
        val mediaItemBuilder = MediaItem.Builder().setUri(uri)
        val lowerUrl = channel.streamUrl.lowercase()
        when {
            lowerUrl.contains(".m3u8") -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            lowerUrl.contains(".mpd") -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
        }

        val exo = player ?: return
        exo.stop()
        exo.setMediaSource(mediaSourceFactory.createMediaSource(mediaItemBuilder.build()))
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun switchChannelByOffset(offset: Int) {
        val list = if (filteredChannels.isNotEmpty()) filteredChannels else allChannels
        if (list.isEmpty()) return
        val currentIdx = list.indexOfFirst { it.id == currentChannel?.id }
        val nextIdx = if (currentIdx < 0) {
            0
        } else {
            (currentIdx + offset + list.size) % list.size
        }
        playChannel(list[nextIdx])
    }

    private fun togglePlayPause() {
        val exo = player ?: return
        exo.playWhenReady = !exo.playWhenReady
        updatePlayPauseUi()
        showOsd(autoHide = true)
    }

    private fun updateOsdInfo(channel: Channel) {
        binding.tvOsdNumber.text = "#${channel.number}"
        binding.tvOsdName.text = channel.name
        binding.tvOsdGroup.text = channel.group
        if (!channel.logoUrl.isNullOrBlank()) {
            Glide.with(binding.ivOsdLogo)
                .load(channel.logoUrl)
                .placeholder(R.drawable.ic_tv_placeholder)
                .error(R.drawable.ic_tv_placeholder)
                .into(binding.ivOsdLogo)
        } else {
            Glide.with(binding.ivOsdLogo).clear(binding.ivOsdLogo)
            binding.ivOsdLogo.setImageResource(R.drawable.ic_tv_placeholder)
        }
    }

    private fun updatePlayPauseUi() {
        val playing = player?.playWhenReady == true && player?.playbackState != Player.STATE_ENDED
        binding.btnPlayPause.setImageResource(
            if (playing) R.drawable.ic_pause else R.drawable.ic_play
        )
        binding.tvOsdStatus.text = getString(
            if (playing) R.string.status_live else R.string.status_paused
        )
    }

    private fun openDrawer() {
        binding.drawerOverlay.visibility = View.VISIBLE
        if (filteredChannels.isNotEmpty()) {
            val activePos = channelAdapter.getActiveIndex()
            binding.rvChannels.scrollToPosition(activePos)
            binding.rvChannels.post {
                val holder = binding.rvChannels.findViewHolderForAdapterPosition(activePos)
                holder?.itemView?.requestFocus() ?: binding.rvChannels.requestFocus()
            }
        } else {
            binding.btnRefreshPlaylist.requestFocus()
        }
    }

    private fun closeDrawer() {
        binding.drawerOverlay.visibility = View.GONE
    }

    private fun isDrawerOpen(): Boolean = binding.drawerOverlay.visibility == View.VISIBLE

    private fun showOsd(autoHide: Boolean) {
        if (currentChannel == null) return
        binding.osdOverlay.visibility = View.VISIBLE
        handler.removeCallbacks(hideOsdRunnable)
        if (autoHide) {
            handler.postDelayed(hideOsdRunnable, OSD_AUTO_HIDE_MS)
        }
    }

    private fun hideOsd() {
        handler.removeCallbacks(hideOsdRunnable)
        binding.osdOverlay.visibility = View.GONE
    }

    private fun showLoading(message: String) {
        binding.tvLoadingMessage.text = message
        binding.loadingOverlay.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        binding.loadingOverlay.visibility = View.GONE
    }

    private fun showError(title: String, message: String) {
        binding.tvErrorTitle.text = title
        binding.tvErrorMessage.text = message
        binding.errorOverlay.visibility = View.VISIBLE
        binding.btnNextOnError.visibility =
            if (allChannels.size > 1) View.VISIBLE else View.GONE
        binding.btnListOnError.visibility =
            if (allChannels.isNotEmpty()) View.VISIBLE else View.GONE
        binding.btnRetry.requestFocus()
    }

    private fun hideError() {
        binding.errorOverlay.visibility = View.GONE
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event == null) return super.onKeyDown(keyCode, event)

        // Biarkan D-pad bekerja normal di dalam drawer atau dialog error
        if (isDrawerOpen() || binding.errorOverlay.visibility == View.VISIBLE) {
            if (keyCode == KeyEvent.KEYCODE_MENU) {
                if (isDrawerOpen()) closeDrawer()
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        // Kontrol remote TV saat menonton layar penuh
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER -> {
                if (binding.osdOverlay.visibility == View.VISIBLE && binding.osdOverlay.hasFocus()) {
                    super.onKeyDown(keyCode, event)
                } else {
                    hideOsd()
                    openDrawer()
                    true
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_MENU -> {
                hideOsd()
                openDrawer()
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                showOsd(autoHide = true)
                true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_CHANNEL_UP -> {
                switchChannelByOffset(-1)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                switchChannelByOffset(1)
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                togglePlayPause()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (binding.osdOverlay.visibility == View.VISIBLE) {
            handler.removeCallbacks(hideOsdRunnable)
            handler.postDelayed(hideOsdRunnable, OSD_AUTO_HIDE_MS)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStart() {
        super.onStart()
        if (currentChannel != null) {
            player?.playWhenReady = true
        }
    }

    override fun onStop() {
        super.onStop()
        player?.playWhenReady = false
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        private const val OSD_AUTO_HIDE_MS = 4500L
    }
}
