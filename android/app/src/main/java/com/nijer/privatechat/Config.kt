package com.nijer.privatechat

/**
 * ================================================================
 * CONFIG — ekhane Supabase-er tothyo bosbe (setup-er por).
 * Project URL ar anon public key bosao. service_role key KOKHONO na!
 * Web chat host korar por WIFE_WEB_URL-e sei link-ta bosbe —
 * app-er vitore "Wife-er link share koro" button oi link-tai pathabe.
 * ================================================================
 */
object Config {
    const val SUPABASE_URL = "https://vddwnsmrphqozblqpqng.supabase.co"
    const val SUPABASE_ANON_KEY = "sb_publishable_MDWr-UyMyg5W5IDr4lv17w_-_vGbslU"       
    const val WIFE_WEB_URL = "https://azimzubidul-sketch.github.io/private-chat/web/"      

    val isReady: Boolean
        get() = !SUPABASE_URL.contains("YOUR-PROJECT") &&
            !SUPABASE_ANON_KEY.contains("YOUR-")
}
