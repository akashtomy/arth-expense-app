package com.arth.core.invest

/** Readable names for what a statement prints in capitals: brokers, fund houses, companies and schemes. */
object Names {
    // Brand words, not message formats: used to show "Zerodha" for "ZERODHA BROKING LIMITED".
    private val brokers = listOf(
        "zerodha" to "Zerodha", "groww" to "Groww", "nextbillion" to "Groww", "upstox" to "Upstox", "rksv" to "Upstox",
        "angel" to "Angel One", "icici securities" to "ICICI Direct", "hdfc securities" to "HDFC Securities", "kotak securities" to "Kotak Securities",
        "5paisa" to "5paisa", "moneylicious" to "Dhan", "dhan" to "Dhan", "paytm money" to "Paytm Money", "sharekhan" to "Sharekhan",
        "motilal oswal" to "Motilal Oswal", "axis securities" to "Axis Direct", "sbicap" to "SBI Securities", "sbi cap" to "SBI Securities",
        "fyers" to "Fyers", "indmoney" to "INDmoney", "sucheta" to "INDmoney", "geojit" to "Geojit", "iifl" to "IIFL", "edelweiss" to "Nuvama",
        "nuvama" to "Nuvama", "choice" to "Choice", "samco" to "Samco", "aliceblue" to "Alice Blue", "alice blue" to "Alice Blue",
        "kfin" to "KFintech", "cdsl" to "CDSL", "nsdl" to "NSDL",
    )

    private val fundHouses = listOf(
        "parag parikh" to "Parag Parikh", "ppfas" to "Parag Parikh", "aditya birla" to "Aditya Birla Sun Life", "icici prudential" to "ICICI Prudential",
        "mirae" to "Mirae Asset", "nippon" to "Nippon India", "reliance" to "Nippon India", "motilal" to "Motilal Oswal", "mahindra" to "Mahindra Manulife",
        "franklin" to "Franklin Templeton", "kotak" to "Kotak", "hdfc" to "HDFC", "axis" to "Axis", "sbi" to "SBI", "uti" to "UTI", "dsp" to "DSP",
        "tata" to "Tata", "quant" to "quant", "quantum" to "Quantum", "invesco" to "Invesco", "canara robeco" to "Canara Robeco", "hsbc" to "HSBC",
        "bandhan" to "Bandhan", "idfc" to "Bandhan", "edelweiss" to "Edelweiss", "pgim" to "PGIM India", "sundaram" to "Sundaram", "baroda bnp" to "Baroda BNP Paribas",
        "lic mf" to "LIC", "lic " to "LIC", "union" to "Union", "jm financial" to "JM Financial", "navi" to "Navi", "groww" to "Groww", "zerodha" to "Zerodha",
        "whiteoak" to "WhiteOak Capital", "bajaj finserv" to "Bajaj Finserv", "helios" to "Helios", "old bridge" to "Old Bridge", "samco" to "Samco",
        "360 one" to "360 ONE", "iti " to "ITI", "shriram" to "Shriram", "trust" to "Trust", "nj " to "NJ", "taurus" to "Taurus", "bank of india" to "Bank of India",
    )

    fun broker(raw: String?): String? {
        val r = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val l = r.lowercase()
        brokers.firstOrNull { l.contains(it.first) }?.let { return it.second }
        // Unknown broker: its name without the legal words.
        return title(r.replace(Regex("(?i)\\b(broking|brokers?|securities|stock|share|capital|services|invest(?:ment)?s?|tech|private|pvt|limited|ltd|india|\\(.*\\))\\b\\.?"), " "))
            .trim().ifEmpty { title(r) }
    }

    fun fundHouse(schemeName: String): String? {
        val l = " " + schemeName.lowercase() + " "
        return fundHouses.firstOrNull { l.contains(" " + it.first) }?.second
    }

    private val upper = setOf(
        "ICICI", "HDFC", "SBI", "ITC", "TCS", "LIC", "ETF", "ELSS", "BSE", "NSE", "IDFC", "UTI", "DSP", "HSBC", "PPFAS", "IT", "MRF", "ONGC", "NTPC",
        "BHEL", "GAIL", "IRCTC", "IRFC", "HAL", "BEL", "L&T", "M&M", "PSU", "US", "S&P", "AU", "IDBI", "REC", "PFC", "NHPC", "SJVN", "IOC", "BPCL", "HPCL",
        "DLF", "NCC", "GMR", "ABB", "TVS", "JSW", "UPL", "PI", "SRF", "CDSL", "NSDL", "CAMS", "FMCG", "ESG", "MNC", "EV", "AI", "SGB", "NCD", "LTIM", "HCL",
        "IIFL", "KPIT", "RBL", "PNB", "BOB", "IOB", "NMDC", "SAIL", "CESC", "BSES", "GIC", "NIACL", "IEX", "MCX", "CPSE", "BHARAT", "FOF", "AMC",
    )

    private fun title(s: String): String = s.trim().replace(Regex("\\s+"), " ").split(' ').joinToString(" ") { w ->
        val bare = w.trim(',', '.', '-')
        when {
            bare.uppercase() in upper -> w.uppercase()
            bare.equals("bees", true) -> "BeES"
            w.any { it.isLetter() } -> w.lowercase().replaceFirstChar { it.uppercase() }
            else -> w
        }
    }

    /** "ATHER ENERGY LIMITED - EQUITY SHARES" → "Ather Energy". */
    fun company(raw: String): String = title(
        raw.replace(Regex("(?i)[-#]?\\s*(equity shares?|eq(?:uity)?\\b|new\\b|fv\\s*rs\\.?\\s*[\\d.]+|shares?\\b)"), " ")
            .replace(Regex("(?i)\\b(limited|ltd\\.?|pvt\\.?)\\s*$"), "").replace(Regex("(?i)\\b(limited|ltd\\.?)\\b"), "")
            .replace(Regex("[#*]"), " ").trim(' ', '-', ',', '.'),
    ).ifEmpty { title(raw) }

    /** "PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN - GROWTH" → ("Parag Parikh Flexi Cap Fund", "Direct · Growth"). */
    fun scheme(raw: String): Pair<String, String> {
        val r = raw.replace(Regex("\\s+"), " ").trim()
        val plan = listOfNotNull(
            when { Regex("(?i)\\bdirect\\b").containsMatchIn(r) -> "Direct"; Regex("(?i)\\bregular\\b").containsMatchIn(r) -> "Regular"; else -> null },
            when { Regex("(?i)\\bgrowth\\b").containsMatchIn(r) -> "Growth"; Regex("(?i)\\bidcw|dividend\\b").containsMatchIn(r) -> "IDCW"; else -> null },
        ).joinToString(" · ")
        val main = r.split(Regex("\\s+-\\s+|\\s*\\(\\s*")).first()
            .replace(Regex("(?i)\\b(direct|regular)( plan)?\\b.*$"), "").trim(' ', '-')
        return title(main.ifEmpty { r }) to plan
    }
}
