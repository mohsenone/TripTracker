package com.peaks.tracker.ui.peaks

import androidx.lifecycle.ViewModel
import com.peaks.tracker.data.model.Peak
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PeakInfoViewModel : ViewModel() {
    private val _peak = MutableStateFlow<Peak?>(null)
    val peak: StateFlow<Peak?> = _peak.asStateFlow()

    fun setPeak(peak: Peak) {
        _peak.value = peak
    }
}