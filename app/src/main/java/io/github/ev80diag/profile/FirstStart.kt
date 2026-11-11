package io.github.ev80diag.profile

import io.github.ev80diag.data.store.ProfileEntity

/** When the 3-step first-start flow shows: a fresh install only, never on a phone that already has data. */
object FirstStart {
    fun needed(done: Boolean, vans: List<ProfileEntity>, sessionCount: Int, defaultName: String): Boolean =
        !done && vans.size == 1 && vans[0].name == defaultName && sessionCount == 0
}
