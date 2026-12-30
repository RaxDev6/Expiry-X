package com.expiryx.core

/**
 * Deterministic product & category photography mapper matching web/lib/productImages.ts.
 * Always preserves a product's original imageUrl when provided.
 */
object ProductImageMapper {
    private const val Q = "?auto=format&fit=crop&w=800&q=80"

    private const val APPLES = "https://images.unsplash.com/photo-1560806887-1e4cd0b6cbd6$Q"
    private const val BANANAS = "https://images.unsplash.com/photo-1571771894821-ce9b6c11b08e$Q"
    private const val SPINACH = "https://images.unsplash.com/photo-1576045057995-568f588f82fb$Q"
    private const val TOMATOES = "https://images.unsplash.com/photo-1546470427-e26264be0b11$Q"
    private const val PRODUCE = "https://images.unsplash.com/photo-1610832958506-aa56368176cf$Q"

    private const val MILK = "https://images.unsplash.com/photo-1550583724-b2692b85b150$Q"
    private const val YOGURT = "https://images.unsplash.com/photo-1488477181946-6428a0291777$Q"
    private const val CHEESE = "https://images.unsplash.com/photo-1486297678162-eb2a19b0a32d$Q"
    private const val EGGS = "https://images.unsplash.com/photo-1582722872445-44dc5f7e3c8f$Q"
    private const val BREAD = "https://images.unsplash.com/photo-1509440159596-0249088772ff$Q"
    private const val BAGELS = "https://images.unsplash.com/photo-1585478259715-876acc5be8eb$Q"

    private const val CHIPS = "https://images.unsplash.com/photo-1566478989037-eec170784d0b$Q"
    private const val PASTA = "https://images.unsplash.com/photo-1551462147-ff29053bfc14$Q"
    private const val CEREAL = "https://images.unsplash.com/photo-1521483451569-e33803c0330c$Q"
    private const val PANTRY = "https://images.unsplash.com/photo-1584473457406-6240486418e9$Q"

    private const val JUICE = "https://images.unsplash.com/photo-1600271886742-f049cd451bba$Q"
    private const val COFFEE = "https://images.unsplash.com/photo-1509042239860-f550ce710b93$Q"
    private const val TEA = "https://images.unsplash.com/photo-1556679343-c7306c1976bc$Q"
    private const val WATER = "https://images.unsplash.com/photo-1548839140-29a749e1cf4d$Q"

    private const val SHAMPOO = "https://images.unsplash.com/photo-1535585209827-a15fcdbc4c2d$Q"
    private const val SKINCARE = "https://images.unsplash.com/photo-1556228578-0d85b1a4d571$Q"
    private const val HOUSEHOLD = "https://images.unsplash.com/photo-1585421514284-efb74c2b69ba$Q"
    private const val FROZEN = "https://images.unsplash.com/photo-1563805042-7684c019e1cb$Q"

    private val keywordRules = listOf(
        Regex("\\b(apple|apples|fuji|gala)\\b", RegexOption.IGNORE_CASE) to APPLES,
        Regex("\\b(banana|bananas)\\b", RegexOption.IGNORE_CASE) to BANANAS,
        Regex("\\b(spinach|kale|lettuce|greens|arugula)\\b", RegexOption.IGNORE_CASE) to SPINACH,
        Regex("\\b(tomato|tomatoes)\\b", RegexOption.IGNORE_CASE) to TOMATOES,
        Regex("\\b(milk|oat milk|almond milk|cream)\\b", RegexOption.IGNORE_CASE) to MILK,
        Regex("\\b(yogurt|yoghurt|curd|kefir)\\b", RegexOption.IGNORE_CASE) to YOGURT,
        Regex("\\b(cheese|cheddar|mozzarella|paneer|butter)\\b", RegexOption.IGNORE_CASE) to CHEESE,
        Regex("\\b(egg|eggs)\\b", RegexOption.IGNORE_CASE) to EGGS,
        Regex("\\b(bagel|bagels|croissant|muffin|bun|roll)\\b", RegexOption.IGNORE_CASE) to BAGELS,
        Regex("\\b(bread|loaf|sourdough|baguette|toast|bakery)\\b", RegexOption.IGNORE_CASE) to BREAD,
        Regex("\\b(chip|chips|crisp|crisps|snack|popcorn|pretzel|cookie|biscuit)\\b", RegexOption.IGNORE_CASE) to CHIPS,
        Regex("\\b(pasta|noodle|spaghetti|macaroni|rice|grain)\\b", RegexOption.IGNORE_CASE) to PASTA,
        Regex("\\b(cereal|oat|oats|granola|muesli)\\b", RegexOption.IGNORE_CASE) to CEREAL,
        Regex("\\b(juice|smoothie|orange|mango drink)\\b", RegexOption.IGNORE_CASE) to JUICE,
        Regex("\\b(coffee|espresso|latte|brew)\\b", RegexOption.IGNORE_CASE) to COFFEE,
        Regex("\\b(tea|matcha|kombucha)\\b", RegexOption.IGNORE_CASE) to TEA,
        Regex("\\b(water|soda|sparkling|beverage|drink)\\b", RegexOption.IGNORE_CASE) to WATER,
        Regex("\\b(shampoo|conditioner|soap|wash|lotion)\\b", RegexOption.IGNORE_CASE) to SHAMPOO,
        Regex("\\b(serum|cream|moisturizer|cosmetic|skincare|sunscreen)\\b", RegexOption.IGNORE_CASE) to SKINCARE,
        Regex("\\b(detergent|cleaner|bleach|dish|sponge|household|paper|tissue)\\b", RegexOption.IGNORE_CASE) to HOUSEHOLD,
        Regex("\\b(frozen|ice cream|gelato|sorbet|peas)\\b", RegexOption.IGNORE_CASE) to FROZEN
    )

    private val categoryRules = listOf(
        Regex("fruit|veg|produce", RegexOption.IGNORE_CASE) to PRODUCE,
        Regex("dairy", RegexOption.IGNORE_CASE) to MILK,
        Regex("bakery|bread", RegexOption.IGNORE_CASE) to BREAD,
        Regex("snack|packaged", RegexOption.IGNORE_CASE) to CHIPS,
        Regex("beverag|drink", RegexOption.IGNORE_CASE) to JUICE,
        Regex("personal|care|cosmetic|beauty|health", RegexOption.IGNORE_CASE) to SKINCARE,
        Regex("household|clean|home", RegexOption.IGNORE_CASE) to HOUSEHOLD,
        Regex("frozen", RegexOption.IGNORE_CASE) to FROZEN
    )

    fun resolve(name: String?, category: String? = null, imageUrl: String? = null): String {
        if (!imageUrl.isNullOrBlank() && (imageUrl.startsWith("http://") || imageUrl.startsWith("https://"))) {
            return imageUrl
        }
        val n = name.orEmpty()
        for ((pattern, url) in keywordRules) {
            if (pattern.containsMatchIn(n)) return url
        }
        val c = category.orEmpty()
        for ((pattern, url) in categoryRules) {
            if (pattern.containsMatchIn(c)) return url
        }
        return PANTRY
    }
}
