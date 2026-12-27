package app.punchring.core

/** 링을 숨길지 정한다. 안드로이드 없이 시험한다. */
object HideRules {
    /** front 는 지금 화면에 보이는 앱. 모르거나 잠금 화면 뒤에 있으면 null. landscape 는 접은 화면·보통 폰이 누워 있나 */
    fun hide(
        enabled: Boolean, front: String?, landscape: Boolean,
        hideFinance: Boolean, hideLandscape: Boolean, hiddenApps: Set<String>,
    ): Boolean = when {
        !enabled -> true
        hideLandscape && landscape -> true
        front == null -> false
        else -> front in hiddenApps || hideFinance && isFinance(front)
    }

    /** 이름을 점으로 나눈 조각마다 본다. 글자 일부만 겹치는 앱(display 등)을 잡지 않으려고. */
    fun isFinance(pkg: String): Boolean {
        val name = pkg.lowercase()
        if (PREFIXES.any { name == it || name.startsWith("$it.") }) return true
        return name.split('.').any { part ->
            part in PARTS || part.endsWith("bank") || part.startsWith("bank") || "banking" in part ||
                part.endsWith("pay") || CARDS.any { part.startsWith(it) }
        }
    }

    private val CARDS = listOf(
        "kbcard", "shcard", "shinhancard", "samsungcard", "hyundaicard", "lottecard", "wooricard", "hanacard",
        "hanaskcard", "bccard", "nhcard", "ibkcard", "appcard",
    )
    private val PARTS = setOf("spaylite", "payapp", "securities", "mts", "authenticator", "authenticator2", "walletnfcrel")

    /** 조각만 봐서는 모르는 앱. 이 이름과 같거나 이 이름 아래(점 뒤)면 맞다. 2026-12 플레이 스토어에서 확인한 이름이다. */
    private val PREFIXES = listOf(
        // 은행·상호금융
        "com.kbstar", "com.shinhan", "com.kebhana", "nh.smart", "com.nonghyup", "com.ibk", "com.knb", "com.suhyup", "com.smg",
        "kr.co.dgb", "com.epost.psf", "kr.or.nfcf", "co.kr.kdb", "com.kbsavings", "kr.co.ibksb", "com.woorifsb",
        "com.acuonsavingsbank", "viva.republica.toss",
        // 카드
        "net.ib.android.smcard", "com.lcacapp", "kvp.jjy",
        // 증권·가상자산
        "com.kbsec", "com.shinhaninvest", "com.miraeasset", "com.samsungpop", "com.truefriend", "com.kiwoom", "com.wooriwm",
        "com.wooriib", "com.hanasec", "com.daishin", "com.ebest", "com.yuanta", "com.eugenefn", "com.sks.android", "kr.com.wink",
        "com.dbfi", "com.hmsec", "com.imeritz", "com.ibks", "plus.steps.sapp", "com.dunamu", "com.btckorea", "coinone.co.kr",
        "com.korbit",
        // 간편결제
        "com.lottemembers", "com.ssg.serviceapp.android.egiftcertificate",
        // 본인인증·공공 인증
        "com.sktelecom.tauth", "com.kt.ktauth", "com.lguplus.smartotp", "kr.go.mobileid", "kr.go.nts", "kr.go.minwon",
        "com.niceid", "com.kica", "com.ubikey", "com.crosscert", "com.dreamsecurity", "com.kftc", "org.kftc", "kr.or.kftc",
    )
}
