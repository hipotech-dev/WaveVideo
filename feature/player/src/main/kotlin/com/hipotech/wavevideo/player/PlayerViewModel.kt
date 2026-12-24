package com.hipotech.wavevideo.player

import androidx.lifecycle.ViewModel
import com.hipotech.wavevideo.playback.PlaybackCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Only hands the app-wide session to the screen; it owns and releases nothing. */
@HiltViewModel
class PlayerViewModel @Inject constructor(val playback: PlaybackCoordinator) : ViewModel()
