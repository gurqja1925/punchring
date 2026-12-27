package app.punchring.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HideRulesTest {
    private fun hide(
        front: String? = "com.kakao.talk", enabled: Boolean = true, landscape: Boolean = false,
        finance: Boolean = true, hideLandscape: Boolean = true, apps: Set<String> = emptySet(),
    ) = HideRules.hide(enabled, front, landscape, finance, hideLandscape, apps)

    @Test fun financeApps() = listOf(
        "com.kbstar.kbbank", "com.kbcard.cxh.appcard", "com.kbsec.mts.iplustarngm2", "com.shinhan.sbanking", "com.shcard.smartpay",
        "com.shinhaninvest.nsmts", "com.wooribank.smart.npib", "com.wooricard.smartapp", "com.hanabank.oqf", "com.hanaskcard.paycla",
        "nh.smart.banking", "nh.smart.nhallonepay", "nh.smart.nhcok", "com.ibk.android.ionebank", "com.scbank.ma30", "com.kakaobank.channel",
        "com.kakaopay.app", "com.kbankwith.smartbank", "viva.republica.toss", "kr.co.busanbank.mbp", "kr.co.dgb.dgbm", "com.knb.psb",
        "com.kjbank.asb.pbanking", "kr.co.jbbank.privatebank", "com.jejubank.smartnew", "com.suhyup.pesmb", "com.smg.spbs", "kr.co.cu.onbank",
        "com.epost.psf.sdsi", "com.sbi.saidabank", "com.cabsoft.oksavingbank", "kr.co.welcomebank.omb", "net.ib.android.smcard",
        "com.samsungcard.shopping", "com.hyundaicard.appcard", "com.lcacApp", "kvp.jjy.MispAndroid320", "com.miraeasset.trade",
        "com.samsungpop.android.mpop", "com.truefriend.neosmartarenewal", "com.kiwoom.heromts", "com.wooriwm.txsmart", "com.hanasec.stock",
        "com.daishin", "com.dunamu.exchange", "com.btckorea.bithumb", "coinone.co.kr.official", "com.nhnent.payapp", "com.naverfin.payapp",
        "com.mysmilepay.app", "com.samsung.android.spay", "com.google.android.apps.walletnfcrel", "com.sktelecom.tauth", "com.kt.ktauth",
        "com.lguplus.smartotp", "kr.go.mobileid", "kr.go.nts.android", "com.google.android.apps.authenticator2", "com.azure.authenticator",
    ).forEach { assertTrue(it, HideRules.isFinance(it)) }

    @Test fun otherApps() = listOf(
        "com.kakao.talk", "com.nhn.android.search", "com.google.android.youtube", "com.samsung.android.app.spage", "com.sec.android.app.launcher",
        "com.example.displayspayload", "com.netflix.mediaclient", "com.android.vending", "com.coupang.mobile", "com.example.flashcards",
        "com.example.postcard", "com.google.android.projection.gearhead", "com.samsung.android.messaging", "com.sktelecom.tmap", "com.kt.mhn",
        "com.spotify.music", "com.example.replay", "com.example.powerbanker.game",
    ).forEach { assertFalse(it, HideRules.isFinance(it)) }

    @Test fun rules() {
        assertFalse(hide())
        assertFalse(hide(front = null))
        assertTrue(hide(enabled = false))
        assertTrue(hide(front = "viva.republica.toss"))
        assertFalse(hide(front = "viva.republica.toss", finance = false))
        assertTrue(hide(apps = setOf("com.kakao.talk")))
        assertTrue(hide(landscape = true))
        assertFalse(hide(landscape = true, hideLandscape = false))
    }
}
