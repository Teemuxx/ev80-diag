package io.github.ev80diag.ui.screen

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.ev80diag.calc.RangeEstimator
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.service.Recorder
import io.github.ev80diag.settings.AppSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@OptIn(ExperimentalCoroutinesApi::class)
class LiveViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Ev80Database.get(app)
    private val settings = AppSettings(app)

    val profileId: StateFlow<Long?> = ActiveProfile.flow(app).map { it?.id }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The van's long-run consumption from all stored drives (the range's base). */
    private val prior: Flow<Double> = profileId.flatMapLatest { id ->
        if (id == null) flowOf(RangeEstimator.DEFAULT_PRIOR_KWH_PER_100)
        else db.sessions().driveTotals(id, 0, Long.MAX_VALUE).map { t -> RangeEstimator.prior(t.km, t.kwh) }
    }

    val ui: StateFlow<LiveUi?> = combine(Recorder.state, prior) { st, prior ->
        LiveUiBuilder.build(st, prior, LiveThresholds(settings.spreadWarnMv, settings.lowCellMv))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
