package io.github.ev80diag.ui.screen

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.ev80diag.calc.RangeEstimator
import io.github.ev80diag.data.PrefsKeyValue
import io.github.ev80diag.data.store.DriveTotals
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.service.Recorder
import io.github.ev80diag.settings.AppSettings
import io.github.ev80diag.ui.tiles.TileContext
import io.github.ev80diag.ui.tiles.TileLayoutStore
import io.github.ev80diag.ui.tiles.TileSpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Live: the cell and power cards, and six tiles the owner chooses (long-press). */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Ev80Database.get(app)
    private val settings = AppSettings(app)
    private val store = TileLayoutStore(PrefsKeyValue(app.getSharedPreferences("ev80_tiles", Context.MODE_PRIVATE)))
    private val none = DriveTotals(0.0, 0.0)

    private val profileId: StateFlow<Long?> = ActiveProfile.flow(app).map { it?.id }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _layout = MutableStateFlow(store.load())
    val layout: StateFlow<List<TileSpec>> = _layout

    fun set(slot: Int, spec: TileSpec) {
        _layout.value = _layout.value.toMutableList().also { it[slot] = spec }
        store.save(_layout.value)
    }

    private val allTime: Flow<DriveTotals> = profileId.flatMapLatest { id ->
        if (id == null) flowOf(none) else db.sessions().driveTotals(id, 0, Long.MAX_VALUE)
    }

    /** Drives since the end of the newest charge (all drives when there is none). */
    private val sinceCharge: Flow<DriveTotals> = profileId.flatMapLatest { id ->
        if (id == null) flowOf(none)
        else db.sessions().lastCharge(id).flatMapLatest { c -> db.sessions().driveTotals(id, c?.endMs ?: c?.startMs ?: 0, Long.MAX_VALUE) }
    }

    private val lastDrive: Flow<DriveTotals?> = profileId.flatMapLatest { id ->
        if (id == null) flowOf(null)
        else db.sessions().lastDrive(id).map { s -> s?.distanceKm?.let { km -> DriveTotals(km, s.driveKwh ?: 0.0) } }
    }

    val context: StateFlow<TileContext?> = combine(Recorder.state, allTime, sinceCharge, lastDrive) { st, all, since, last ->
        val live = LiveUiBuilder.build(st, RangeEstimator.prior(all.km, all.kwh), LiveThresholds(settings.spreadWarnMv, settings.lowCellMv))
        TileContext(live, st, since, all, last)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
