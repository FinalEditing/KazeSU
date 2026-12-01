package com.kazesu.manager.data.hideapps

import com.kazesu.manager.Natives

enum class HideappSmartCategory {
    NONE,
    BANKING,
    WALLET,
    GAMING,
    DETECTOR,
    WORK_GOV,
}

enum class HideappProfile(val id: Int) {
    GLOBAL(Natives.HIDEAPP_PROFILE_GLOBAL),
    BANKING(Natives.HIDEAPP_PROFILE_BANKING),
    GAMING(Natives.HIDEAPP_PROFILE_GAMING),
    LIGHT(Natives.HIDEAPP_PROFILE_LIGHT),
    CUSTOM(Natives.HIDEAPP_PROFILE_CUSTOM);

    companion object {
        fun fromId(id: Int): HideappProfile =
            entries.firstOrNull { it.id == id } ?: GLOBAL

        fun resolveEffectiveFlags(profile: HideappProfile, customFlags: Int, globalFlags: Int): Int {
            return when (profile) {
                GLOBAL -> globalFlags
                BANKING -> Natives.HIDEAPP_FLAGS_PROFILE_BANKING
                GAMING -> Natives.HIDEAPP_FLAGS_PROFILE_GAMING
                LIGHT -> Natives.HIDEAPP_FLAGS_PROFILE_LIGHT
                CUSTOM -> customFlags
            }
        }
    }
}

object HideappsSmartDetector {

    private val IGNORED_CORE_PREFIXES = listOf(
        "com.android.",
        "android.",
        "com.qualcomm.",
        "com.qti.",
        "com.xiaomi.",
        "com.miui.",
        "vendor.",
        "org.lineageos.",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.webview",
    )

    private val DETECTOR_PACKAGES = setOf(
        "io.github.vvb2060.mahoshojo",
        "com.zhenxi.hunter",
        "io.github.huskydg.memorydetector",
        "com.reveny.nativecheck",
        "io.github.vvb2060.keyattestation",
        "rikka.safetynetchecker",
        "gr.nikolasspyr.integritycheck",
        "com.byxiaorun.detector",
        "icu.nullptr.applistdetector",
        "com.tb.checker",
        "com.scottyab.rootbeer.sample",
        "com.joeykrim.rootcheck",
        "com.kimchangyoun.rootbeerFresh.sample",
        "io.github.mhmrdd.libxposed.detector",
        "com.eltavine.duckdetector",
    )

    private val DETECTOR_TOKENS = listOf(
        "mahoshojo",
        "applistdetector",
        "nativecheck",
        "nativedetector",
        "duckdetector",
        "keyattestation",
        "integritycheck",
        "safetynet",
        "rootcheck",
        "rootbeer",
        "ruru",
        "lunadetector",
    )

    private val EXACT_WALLET_PACKAGES = setOf(
        "com.google.android.apps.walletnfcrel",
        "com.google.android.apps.nbu.paisa.user",
        "com.samsung.android.spay",
        "com.fawry.myfawry",
        "com.egypt.instapay",
        "com.stcpay.android",
        "com.paypal.android.p2pmobile",
        "com.revolut.revolut",
        "com.transferwise.android",
        "com.binance.dev",
        "com.coinbase.android",
        "com.wallet.crypto.trustapp",
        "com.telda.app",
        "com.valu.android",
        "com.vodafone.vodafonecash",
        "com.orange.orangecash",
    )

    private val BANKING_TOKENS = listOf(
        "mobilebank",
        "banking",
        "ebank",
        "instapay",
        "alrajhi",
        "alahli",
        "riyadbank",
        "banquemisr",
        "nbe.",
        "cib.",
        "qnb.",
        "alexbank",
        "barclays",
        "hsbc",
        "citibank",
        "bankofamerica",
        "wellsfargo",
        "chase.",
        "lloyds",
        "monzo",
        "starlingbank",
        "enbd",
        "adcb",
        "fintech",
    )

    private val WALLET_TOKENS = listOf(
        "wallet",
        "fawry",
        "stcpay",
        "urpay",
        "paypal",
        "revolut",
        "cashapp",
        "venmo",
        "paytm",
        "binance",
        "coinbase",
        "trustapp",
        "klivvr",
        "telda",
        "myfawry",
    )

    private val GAMING_PREFIXES = listOf(
        "com.tencent.ig",
        "com.pubg.",
        "com.activision.callofduty",
        "com.dts.freefire",
        "com.miHoYo.",
        "com.HoYoverse.",
        "com.kurogame.",
        "com.roblox.client",
        "com.supercell.",
        "com.riotgames.",
        "com.ea.gp.fifamobile",
        "jp.konami.pesam",
        "com.nianticlabs.",
        "com.netease.",
        "com.garena.",
        "com.mobile.legends",
    )

    private val WORK_GOV_PREFIXES = listOf(
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator",
        "com.microsoft.windowsintune",
        "sa.gov.",
        "eg.gov.",
        "ae.gov.",
    )

    private val WORK_GOV_TOKENS = listOf(
        "absher",
        "tawakkalna",
        "nafath",
        "digitalegypt",
        "authenticator",
        "companyportal",
        "intune",
    )

    private val COMPANION_CLOAK_CANDIDATES = setOf(
        "com.obsidian.studio",
        "org.lsposed.manager",
        "io.github.lsposed.manager",
        "com.termux",
        "com.termux.api",
        "com.termux.boot",
        "com.termux.styling",
        "com.termux.tasker",
        "com.termux.widget",
        "moe.shizuku.privileged.api",
        "moe.shizuku.redirectstorage",
        "rikka.appops",
        "com.aistra.hail",
        "bin.mt.plus",
        "bin.mt.plus.canary",
        "bin.mt.termex",
        "com.topjohnwu.magisk",
        "io.github.huskydg.magisk",
        "me.weishu.kernelsu",
        "me.bmax.apatch",
        "com.sukisu.ultra",
        "com.sevtinge.hyperceiler",
        "github.tornaco.android.thanos",
        "tornaco.apps.shortx",
        "com.omarea.vtools",
        "io.github.qauxv",
        "xzr.konabess",
        "xzr.hkf",
        "me.gm.cleaner",
        "com.google.android.hmal",
        "org.lsposed.hide_my_applist",
        "ts.io.trickystore",
        "io.github.beakthoven.TrickyStoreOSS",
    )

    private val COMPANION_TOKENS = listOf(
        "hidemyapplist",
        "trickystore",
        "lsposed",
        "corepatch",
        "shamiko",
        "zygisk",
        "playintegrityfix",
        "waenhancer",
    )

    fun classify(packageName: String, appLabel: String = ""): HideappSmartCategory {
        val pkg = packageName.trim().lowercase()
        val label = appLabel.trim().lowercase()
        if (pkg.isEmpty()) return HideappSmartCategory.NONE

        if (pkg in DETECTOR_PACKAGES || DETECTOR_TOKENS.any { it in pkg }) {
            return HideappSmartCategory.DETECTOR
        }
        if (pkg in EXACT_WALLET_PACKAGES) {
            return HideappSmartCategory.WALLET
        }
        if (GAMING_PREFIXES.any { pkg.startsWith(it.lowercase()) }) {
            return HideappSmartCategory.GAMING
        }

        val isCorePrefix = IGNORED_CORE_PREFIXES.any { pkg.startsWith(it) }
        if (!isCorePrefix && WORK_GOV_PREFIXES.any { pkg.startsWith(it) } ||
            WORK_GOV_TOKENS.any { it in pkg }
        ) {
            return HideappSmartCategory.WORK_GOV
        }

        if (isCorePrefix) return HideappSmartCategory.NONE

        if (BANKING_TOKENS.any { it in pkg } ||
            label.contains("bank") ||
            label.contains("بنك") ||
            label.contains("مصرف")
        ) {
            return HideappSmartCategory.BANKING
        }
        if (WALLET_TOKENS.any { it in pkg } ||
            label.contains("محفظ") ||
            label.contains("instapay")
        ) {
            return HideappSmartCategory.WALLET
        }
        return HideappSmartCategory.NONE
    }

    fun recommendedProfile(category: HideappSmartCategory): HideappProfile {
        return when (category) {
            HideappSmartCategory.BANKING,
            HideappSmartCategory.WALLET,
            HideappSmartCategory.DETECTOR,
            HideappSmartCategory.WORK_GOV -> HideappProfile.BANKING
            HideappSmartCategory.GAMING -> HideappProfile.GAMING
            HideappSmartCategory.NONE -> HideappProfile.GLOBAL
        }
    }

    fun isAutoHideEligible(category: HideappSmartCategory): Boolean {
        return category == HideappSmartCategory.BANKING ||
            category == HideappSmartCategory.WALLET ||
            category == HideappSmartCategory.DETECTOR ||
            category == HideappSmartCategory.WORK_GOV
    }

    fun isKnownCompanionApp(packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return false
        if (pkg in COMPANION_CLOAK_CANDIDATES) return true
        val lower = pkg.lowercase()
        if (IGNORED_CORE_PREFIXES.any { lower.startsWith(it) }) return false
        return COMPANION_TOKENS.any { it in lower }
    }

    fun isCompanionCandidate(packageName: String, metaData: android.os.Bundle?): Boolean {
        if (isKnownCompanionApp(packageName)) return true
        if (metaData == null) return false
        return metaData.containsKey("xposedmodule") || metaData.containsKey("xposedminversion")
    }

    val presetRecoveryPaths: List<String> = listOf(
        "/sdcard/TWRP",
        "/sdcard/Fox",
        "/sdcard/OrangeFox",
        "/sdcard/PBRP",
    )

    val presetTmpProbePaths: List<String> = listOf(
        "/data/local/tmp/ksu",
        "/data/local/tmp/frida",
        "/data/local/tmp/re.frida.server",
        "/data/local/tmp/lsposed",
        "/sdcard/MT2",
    )
}
