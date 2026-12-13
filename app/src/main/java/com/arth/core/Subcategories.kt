package com.arth.core

/** A finer type inside a category, e.g. Electricity inside Bills and recharges. */
data class Subcategory(
    val id: String,
    val parentId: String,
    val name: String,
    val icon: String,
    val custom: Boolean = false,
)

/**
 * Built-in sub-categories with merchant keywords, plus the person's own.
 * Keywords describe merchants and services, not any bank's message format; first match within a category wins.
 */
object Subcategories {
    private class Def(val sub: Subcategory, val words: List<String>)

    private fun d(parent: String, key: String, name: String, icon: String, vararg words: String) =
        Def(Subcategory("$parent.$key", parent, name, icon), words.toList())

    private val defs: List<Def> = listOf(
        // Order inside a category matters: broadband and DTH before mobile, so "Airtel Xstream Fiber" is not a recharge.
        d("bills", "electricity", "Electricity", "⚡", "electricity", "bescom", "tata power", "adani electricity", "msedcl", "mahadiscom", "tneb", "tangedco", "bses", "kseb", "cesc", "torrent power", "uppcl", "wbsedcl", "pspcl", "tsspdcl", "apspdcl", "jvvnl", "discom", "power bill", "electric"),
        d("bills", "broadband", "Broadband and Wi-Fi", "📶", "broadband", "fibernet", "fiber", "fibre", "jiofiber", "xstream", "hathway", "excitel", "act corp", "wifi", "wi fi", "internet"),
        d("bills", "dth", "DTH and cable", "📡", "dth", "tata play", "tatasky", "tata sky", "dish tv", "d2h", "sun direct", "digital tv", "cable tv"),
        d("bills", "gas", "Cooking gas", "🔥", "indane", "hp gas", "hpgas", "bharat gas", "bharatgas", "lpg", "mahanagar gas", "igl", "adani gas", "gas bill", "piped gas", " gas "),
        d("bills", "water", "Water", "🚰", "water", "jal board", "bwssb"),
        d("bills", "mobile", "Mobile recharge", "📱", "recharge", "prepaid", "postpaid", "airtel", "jio", "vodafone", "vi recharge", "bsnl", "mobile bill"),

        d("transport", "cab", "Cabs", "🚕", "uber", "olacabs", " ola ", "rapido", "blusmart", "namma yatri", "taxi", "cab"),
        d("transport", "metro", "Metro and bus", "🚇", "metro", "bmtc", "best bus", "ksrtc", "msrtc", "tsrtc", "redbus", " bus "),
        d("transport", "auto", "Auto rickshaw", "🛺", "auto rickshaw", " auto "),
        d("transport", "parking", "Parking and tolls", "🅿️", "parking", "fastag", "toll"),

        d("dining", "delivery", "Food delivery", "🛵", "swiggy", "zomato", "eatsure", "magicpin"),
        d("dining", "cafe", "Cafés", "☕", "cafe", "café", "coffee", "starbucks", "chaayos", "third wave", "blue tokai", "tea", "chai"),
        d("dining", "canteen", "Office canteen", "🥪", "canteen", "cafeteria", "pluxee", "sodexo"),
        d("dining", "restaurant", "Restaurants", "🍽️", "restaurant", "domino", "mcdonald", "kfc", "pizza", "burger king", "subway", "haldiram", "hotel", "dhaba", "biryani"),

        d("groceries", "quick", "Quick delivery", "⏱️", "blinkit", "zepto", "instamart", "bbnow", "flipkart minutes", "swiggy"),
        d("groceries", "milk", "Milk and dairy", "🥛", "milk", "dairy", "country delight", "milkbasket", "nandini", "amul", "akshayakalpa"),
        d("groceries", "fresh", "Fruit and vegetables", "🥦", "vegetable", "fruit", "sabzi", "fresh"),
        d("groceries", "online", "Online grocery", "🧺", "bigbasket", "big basket", "jiomart", "amazon fresh"),
        d("groceries", "store", "Supermarket", "🏬", "dmart", "avenue supermart", "more retail", "spencer", "ratnadeep", "reliance retail", "supermarket", "star bazaar", "nature's basket", "kirana", "store"),

        d("shopping", "clothes", "Clothes and shoes", "👕", "myntra", "ajio", "h&m", "zara", "westside", "lifestyle", "max fashion", "pantaloons", "uniqlo", "bata", "puma", "nike", "adidas"),
        d("shopping", "electronics", "Electronics", "🎧", "croma", "reliance digital", "vijay sales", "apple store", "samsung", "boat"),
        d("shopping", "beauty", "Beauty and personal care", "💄", "nykaa", "purplle", "mamaearth", "salon"),
        d("shopping", "home", "Home and furniture", "🛋️", "ikea", "pepperfry", "urban ladder", "home centre"),
        d("shopping", "online", "Online shopping", "📦", "amazon", "flipkart", "meesho", "tata cliq", "snapdeal"),

        d("health", "medicines", "Medicines", "💊", "pharmeasy", "1mg", "netmeds", "pharmacy", "medplus", "chemist", "medical store", "medicals"),
        d("health", "lab", "Lab tests", "🧪", "diagnostic", "thyrocare", "lal path", "metropolis", "healthians", " lab "),
        d("health", "fitness", "Fitness", "🏋️", "cult.fit", "cultfit", "gym", "fitness", "yoga"),
        d("health", "doctor", "Doctor and hospital", "🩺", "hospital", "clinic", "practo", "doctor", "apollo", "dental"),

        d("subscriptions", "video", "Video streaming", "📺", "netflix", "hotstar", "prime video", "jiocinema", "zee5", "sonyliv", "youtube"),
        d("subscriptions", "music", "Music and audio", "🎵", "spotify", "jiosaavn", "gaana", "apple music", "audible"),
        d("subscriptions", "apps", "Apps and cloud", "☁️", "google play", "apple.com", "icloud", "google one", "chatgpt", "openai", "microsoft", "linkedin", "adobe", "notion"),

        d("travel", "flights", "Flights", "✈️", "indigo", "air india", "airindia", "akasa", "vistara", "spicejet", "flight"),
        d("travel", "trains", "Trains", "🚆", "irctc", "train"),
        d("travel", "hotels", "Hotels and stays", "🏨", "oyo", "booking.com", "agoda", "airbnb", "hotel", "resort"),
        d("travel", "bookings", "Travel bookings", "🧳", "makemytrip", "goibibo", "cleartrip", "ixigo", "easemytrip", "yatra"),

        d("entertainment", "movies", "Movies", "🎬", "pvr", "inox", "cinepolis", "bookmyshow", "movie"),
        d("entertainment", "events", "Events", "🎟️", "district", "event", "concert", "insider"),
        d("entertainment", "games", "Games", "🎮", "steam", "playstation", "xbox", "game"),

        d("insurance", "health", "Health insurance", "🏥", "health", "star health", "niva bupa", "care health", "mediclaim", "hdfc ergo"),
        d("insurance", "vehicle", "Vehicle insurance", "🚗", "motor", "car insurance", "bike insurance", "two wheeler", "vehicle", "acko"),
        d("insurance", "life", "Life insurance", "❤️", "lic", "life", "term"),

        d("education", "courses", "Courses", "💻", "udemy", "coursera", "upgrad", "unacademy", "byju", "course"),
        d("education", "books", "Books", "📚", "book", "books", "bookstore", "kindle"),
        d("education", "fees", "School and college fees", "🏫", "school", "college", "university", "fees", "tuition"),

        d("household", "repairs", "Repairs and services", "🛠️", "urban company", "urbanclap", "plumber", "electrician", "repair", "service"),
        d("household", "maintenance", "Society maintenance", "🏢", "society", "maintenance", "mygate", "nobrokerhood"),
        d("household", "laundry", "Laundry", "🧺", "laundry", "dry clean", "ironing"),
        d("household", "help", "Domestic help", "🧹", "maid", "cook", "driver", "help"),

        d("investments", "mf", "Mutual funds", "📊", "mutual fund", "sip", "bse star", "cams", "kfintech", "kuvera", "coin"),
        d("investments", "stocks", "Stocks and ETFs", "📈", "zerodha", "groww", "upstox", "iccl", "nse clearing", "indian clearing", "etf", "smallcase"),
        d("investments", "retirement", "NPS and PPF", "🏛️", "nps", "ppf", "pran", "nsdl"),
    )

    val builtIn: List<Subcategory> = defs.map { it.sub }
    private val byId = builtIn.associateBy { it.id }

    @Volatile private var custom: Map<String, Subcategory> = emptyMap()

    /** Makes the person's own sub-categories known everywhere (call with the ledger's list whenever it changes). */
    fun register(list: List<Subcategory>) { custom = list.associateBy { it.id } }

    val all: List<Subcategory> get() = builtIn + custom.values
    fun of(parentId: String): List<Subcategory> = all.filter { it.parentId == parentId }
    fun get(id: String?): Subcategory? = if (id.isNullOrEmpty()) null else byId[id] ?: custom[id]
    fun name(id: String?): String? = get(id)?.name

    /** The sub-category these words point to, only within [categoryId]. */
    fun guess(categoryId: String, text: String): String? {
        val t = " " + text.lowercase().replace(Regex("[^a-z0-9.&@'é]+"), " ") + " "
        // Custom sub-categories match on their own name.
        custom.values.filter { it.parentId == categoryId }.firstOrNull { t.contains(" " + it.name.lowercase() + " ") }?.let { return it.id }
        return defs.firstOrNull { it.sub.parentId == categoryId && it.words.any { w -> matches(t, w) } }?.sub?.id
    }

    /** Short words must stand alone ("tea" is not "steam"); longer ones may be part of a name ("jiofiber"). */
    private fun matches(t: String, w: String): Boolean {
        val word = w.trim()
        return if (word.length <= 4 && ' ' !in word) t.contains(" $word ") else t.contains(w)
    }

    /** Id for a new sub-category: parent + "." + "u_" + a slug of the name, made unique. */
    fun newId(parentId: String, name: String): String {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifEmpty { "sub" }
        var id = "$parentId.u_$slug"
        var n = 2
        while (get(id) != null) { id = "$parentId.u_${slug}_$n"; n++ }
        return id
    }

    /** Emojis offered when the person adds a sub-category. */
    val iconChoices = listOf("🏷️", "⚡", "📱", "📶", "🔥", "🚰", "🚕", "☕", "🍕", "🥛", "👕", "💊", "🎬", "📚", "🛠️", "🐶", "👶", "🎁", "🏋️", "⭐")
}
