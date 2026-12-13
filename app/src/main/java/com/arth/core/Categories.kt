package com.arth.core

data class Category(
    val id: String,
    val name: String,
    val group: CategoryGroup,
    val fixed: Boolean = false,
    /** Colour picked for a custom category (ARGB); built-in ones use the app palette. */
    val colorArgb: Long? = null,
    val custom: Boolean = false,
    /** Emoji shown with a custom category; built-in ones use [Categories.icon]. */
    val icon: String? = null,
)

object Categories {
    val builtIn: List<Category> = listOf(
        Category("salary", "Salary", CategoryGroup.INCOME),
        Category("income_other", "Other income", CategoryGroup.INCOME),
        Category("refund", "Refunds", CategoryGroup.INCOME),
        Category("meal_allowance", "Meal card top-up", CategoryGroup.INCOME),
        Category("rent", "Rent", CategoryGroup.NEED, fixed = true),
        Category("emi", "Loan EMIs", CategoryGroup.NEED, fixed = true),
        Category("bills", "Bills and recharges", CategoryGroup.NEED, fixed = true),
        Category("insurance", "Insurance", CategoryGroup.NEED, fixed = true),
        Category("education", "Education", CategoryGroup.NEED, fixed = true),
        Category("groceries", "Groceries", CategoryGroup.NEED),
        Category("transport", "Transport", CategoryGroup.NEED),
        Category("fuel", "Fuel", CategoryGroup.NEED),
        Category("household", "Household help", CategoryGroup.NEED),
        Category("health", "Health", CategoryGroup.NEED),
        Category("dining", "Food and dining", CategoryGroup.WANT),
        Category("shopping", "Shopping", CategoryGroup.WANT),
        Category("entertainment", "Entertainment", CategoryGroup.WANT),
        Category("subscriptions", "Subscriptions", CategoryGroup.WANT, fixed = true),
        Category("travel", "Travel", CategoryGroup.WANT),
        Category("family", "Sent to family", CategoryGroup.WANT),
        Category("cash", "Cash withdrawal", CategoryGroup.WANT),
        Category("fees", "Bank charges", CategoryGroup.WANT),
        Category("other", "Other", CategoryGroup.WANT),
        Category("investments", "Investments", CategoryGroup.SAVING),
        Category("savings_transfer", "Own account transfer", CategoryGroup.TRANSFER),
        Category("card_payment", "Card bill payment", CategoryGroup.TRANSFER),
    )

    private val byId = builtIn.associateBy { it.id }

    @Volatile private var custom: Map<String, Category> = emptyMap()

    /** Makes the person's own categories known everywhere (call with the ledger's list whenever it changes). */
    fun register(list: List<Category>) { custom = list.associateBy { it.id } }

    val all: List<Category> get() = builtIn + custom.values

    private val icons = mapOf(
        "salary" to "💼", "income_other" to "💰", "refund" to "↩️", "meal_allowance" to "🍱",
        "rent" to "🏠", "emi" to "🏦", "bills" to "💡", "insurance" to "🛡️", "education" to "🎓",
        "groceries" to "🛒", "transport" to "🚕", "fuel" to "⛽", "household" to "🧹", "health" to "💊",
        "dining" to "🍽️", "shopping" to "🛍️", "entertainment" to "🎬", "subscriptions" to "📺", "travel" to "✈️",
        "family" to "👪", "cash" to "💵", "fees" to "🧾", "other" to "📦",
        "investments" to "📈", "savings_transfer" to "🔁", "card_payment" to "💳",
    )

    /** Emojis offered when the person creates a category. */
    val iconChoices = listOf("🐾", "🏋️", "🎮", "👶", "🎁", "💇", "🚗", "🏍️", "📚", "☕", "🍺", "🧘", "🏥", "🐶", "🌱", "🎵", "📱", "🧺", "🛠️", "⭐")

    /** The category's icon, so it is recognised at a glance. */
    fun icon(id: String): String = icons[id] ?: get(id).icon ?: "🏷️"
    fun exists(id: String): Boolean = id in byId || id in custom
    fun get(id: String): Category = byId[id] ?: custom[id] ?: byId.getValue("other")
    fun name(id: String): String = get(id).name

    /** Categories a person chooses between when reviewing a debit. */
    val debitChoices: List<Category> get() = all.filter { it.group != CategoryGroup.INCOME }
    val creditChoices: List<Category> get() = all.filter { it.group == CategoryGroup.INCOME || it.id == "savings_transfer" }

    /** Id for a new custom category: "c_" + a slug of the name, made unique. */
    fun newId(name: String, taken: Set<String>): String {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifEmpty { "category" }
        var id = "c_$slug"
        var n = 2
        while (id in taken || id in byId) { id = "c_${slug}_$n"; n++ }
        return id
    }

    /** Spending that counts against the budget (not income, not moving money between own accounts). */
    fun isSpend(id: String): Boolean = get(id).group in setOf(CategoryGroup.NEED, CategoryGroup.WANT)
    fun isFlexible(id: String): Boolean = isSpend(id) && !get(id).fixed
}

/** Keyword dictionary for Indian merchants. Order matters: first match wins. */
object MerchantDictionary {
    private val entries: List<Pair<String, List<String>>> = listOf(
        "rent" to listOf("rent", "nobroker", "landlord", "house owner"),
        "emi" to listOf("emi", "loan", "bajaj fin", "home loan", "nach"),
        "insurance" to listOf("insurance", "lic of india", "licindia", "hdfc ergo", "star health", "policybazaar", "acko", "niva bupa", "care health"),
        "investments" to listOf("zerodha", "groww", "upstox", "mutual fund", " sip", "sip ", "nps", "ppf", "kuvera", "coin by", "bse star", "nsdl", "cams", "kfintech", "indmoney", "smallcase"),
        "dining" to listOf("swiggy", "zomato", "domino", "mcdonald", "starbucks", "kfc", "eatsure", "pizza", "burger king", "cafe", "restaurant", "chaayos", "haldiram", "subway"),
        "groceries" to listOf("blinkit", "zepto", "bigbasket", "big basket", "dmart", "avenue supermart", "instamart", "jiomart", "kirana", "supermarket", "grocer", "more retail", "spencer", "ratnadeep", "nature's basket", "milk", "dairy"),
        "transport" to listOf("uber", " ola ", "olacabs", "rapido", "metro", "namma yatri", "fastag", "parking", "bmtc", "best bus", "redbus", "blusmart"),
        "fuel" to listOf("petrol", "fuel", "indian oil", "iocl", "hpcl", "bharat petroleum", "bpcl", "shell"),
        "travel" to listOf("indigo", "makemytrip", "goibibo", "air india", "airindia", "cleartrip", "irctc", "booking.com", "agoda", "oyo", "akasa", "vistara", "ixigo", "easemytrip"),
        "subscriptions" to listOf("netflix", "spotify", "hotstar", "prime video", "amazon prime", "youtube", "jiocinema", "zee5", "sonyliv", "apple.com", "google play", "audible", "jiosaavn", "gaana", "chatgpt", "openai", "linkedin premium"),
        "bills" to listOf("airtel", "jio", "vodafone", "vi recharge", "bescom", "tata power", "adani electricity", "electricity", "broadband", "act fibernet", "hathway", " gas ", "water bill", "bbps", "bill pay", "msedcl", "tneb", "bses", "recharge", "dth", "tata play"),
        "health" to listOf("apollo", "pharmeasy", "1mg", "netmeds", "hospital", "clinic", "pharmacy", "medical", "diagnostic", "practo", "medplus", "cult.fit", "cultfit"),
        "education" to listOf("school", "college", "university", "byju", "unacademy", "udemy", "coursera", "tuition", "upgrad"),
        "entertainment" to listOf("bookmyshow", "pvr", "inox", "district", "steam", "playstation"),
        "shopping" to listOf("amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "croma", "reliance digital", "decathlon", "ikea", "tata cliq", "lenskart", "firstcry", "h&m", "zara", "westside", "lifestyle"),
        "household" to listOf("urban company", "urbanclap", " maid ", " cook ", "laundry", "dry clean", "society maintenance", "maintenance"),
    )

    fun lookup(text: String): String? {
        val t = " " + text.lowercase() + " "
        for ((category, words) in entries) {
            if (words.any { t.contains(it) }) return category
        }
        return null
    }
}
