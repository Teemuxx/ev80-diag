package io.github.ev80diag.profile

import android.content.Context
import android.content.res.Configuration
import io.github.ev80diag.R
import io.github.ev80diag.data.store.ProfileEntity
import java.util.Locale

/** When the 3-step first-start flow shows: a fresh install only, never on a phone that already has data. */
object FirstStart {
    /**
     * [defaultNames]: the default van name in every app language. The van is made in the phone's language, and step 1
     * may switch the app to another one (review #5: "Mein EV80" made, English picked → the flow vanished).
     */
    fun needed(done: Boolean, vans: List<ProfileEntity>, sessionCount: Int, defaultNames: Set<String>): Boolean =
        !done && vans.size == 1 && vans[0].name in defaultNames && sessionCount == 0

    /** The default van name in English and German (the app's languages). */
    fun defaultNames(ctx: Context): Set<String> = listOf(Locale.ENGLISH, Locale.GERMAN).map { l ->
        ctx.createConfigurationContext(Configuration(ctx.resources.configuration).apply { setLocale(l) }).getString(R.string.default_van_name)
    }.toSet() + ctx.getString(R.string.default_van_name)
}
