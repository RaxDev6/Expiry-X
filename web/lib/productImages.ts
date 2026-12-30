/**
 * Deterministic product & category photography mapper for ExpiryX.
 * Always preserves a product's original image_url when present.
 * Uses stable pinned studio photography URLs (auto=format serves WebP/AVIF).
 */

const Q = "?auto=format&fit=crop&w=800&q=80";

const PRODUCT_PHOTOS = {
  // Fruits & vegetables
  apples: `https://images.unsplash.com/photo-1560806887-1e4cd0b6cbd6${Q}`,
  bananas: `https://images.unsplash.com/photo-1571771894821-ce9b6c11b08e${Q}`,
  spinach: `https://images.unsplash.com/photo-1576045057995-568f588f82fb${Q}`,
  tomatoes: `https://images.unsplash.com/photo-1546470427-e26264be0b11${Q}`,
  produce: `https://images.unsplash.com/photo-1610832958506-aa56368176cf${Q}`,

  // Dairy & bakery
  milk: `https://images.unsplash.com/photo-1550583724-b2692b85b150${Q}`,
  yogurt: `https://images.unsplash.com/photo-1488477181946-6428a0291777${Q}`,
  cheese: `https://images.unsplash.com/photo-1486297678162-eb2a19b0a32d${Q}`,
  eggs: `https://images.unsplash.com/photo-1582722872445-44dc5f7e3c8f${Q}`,
  bread: `https://images.unsplash.com/photo-1509440159596-0249088772ff${Q}`,
  bagels: `https://images.unsplash.com/photo-1585478259715-876acc5be8eb${Q}`,

  // Packaged food & snacks
  chips: `https://images.unsplash.com/photo-1566478989037-eec170784d0b${Q}`,
  pasta: `https://images.unsplash.com/photo-1551462147-ff29053bfc14${Q}`,
  cereal: `https://images.unsplash.com/photo-1521483451569-e33803c0330c${Q}`,
  pantry: `https://images.unsplash.com/photo-1584473457406-6240486418e9${Q}`,

  // Beverages
  juice: `https://images.unsplash.com/photo-1600271886742-f049cd451bba${Q}`,
  coffee: `https://images.unsplash.com/photo-1509042239860-f550ce710b93${Q}`,
  water: `https://images.unsplash.com/photo-1548839140-29a749e1cf4d${Q}`,
  tea: `https://images.unsplash.com/photo-1556679343-c7306c1976bc${Q}`,

  // Personal care & cosmetics
  shampoo: `https://images.unsplash.com/photo-1535585209827-a15fcdbc4c2d${Q}`,
  skincare: `https://images.unsplash.com/photo-1556228578-0d85b1a4d571${Q}`,

  // Household essentials
  household: `https://images.unsplash.com/photo-1585421514284-efb74c2b69ba${Q}`,

  // Frozen food
  frozen: `https://images.unsplash.com/photo-1563805042-7684c019e1cb${Q}`,
} as const;

const KEYWORD_RULES: Array<[RegExp, string]> = [
  [/\b(apple|apples|fuji|gala)\b/i, PRODUCT_PHOTOS.apples],
  [/\b(banana|bananas)\b/i, PRODUCT_PHOTOS.bananas],
  [/\b(spinach|kale|lettuce|greens|arugula)\b/i, PRODUCT_PHOTOS.spinach],
  [/\b(tomato|tomatoes)\b/i, PRODUCT_PHOTOS.tomatoes],
  [/\b(milk|oat milk|almond milk|cream)\b/i, PRODUCT_PHOTOS.milk],
  [/\b(yogurt|yoghurt|curd|kefir)\b/i, PRODUCT_PHOTOS.yogurt],
  [/\b(cheese|cheddar|mozzarella|paneer|butter)\b/i, PRODUCT_PHOTOS.cheese],
  [/\b(egg|eggs)\b/i, PRODUCT_PHOTOS.eggs],
  [/\b(bagel|bagels|croissant|muffin|bun|roll)\b/i, PRODUCT_PHOTOS.bagels],
  [/\b(bread|loaf|sourdough|baguette|toast|bakery)\b/i, PRODUCT_PHOTOS.bread],
  [/\b(chip|chips|crisp|crisps|snack|popcorn|pretzel|cookie|biscuit)\b/i, PRODUCT_PHOTOS.chips],
  [/\b(pasta|noodle|spaghetti|macaroni|rice|grain)\b/i, PRODUCT_PHOTOS.pasta],
  [/\b(cereal|oat|oats|granola|muesli)\b/i, PRODUCT_PHOTOS.cereal],
  [/\b(juice|smoothie|orange|mango drink)\b/i, PRODUCT_PHOTOS.juice],
  [/\b(coffee|espresso|latte|brew)\b/i, PRODUCT_PHOTOS.coffee],
  [/\b(tea|matcha|kombucha)\b/i, PRODUCT_PHOTOS.tea],
  [/\b(water|soda|sparkling|beverage|drink)\b/i, PRODUCT_PHOTOS.water],
  [/\b(shampoo|conditioner|soap|wash|lotion)\b/i, PRODUCT_PHOTOS.shampoo],
  [/\b(serum|cream|moisturizer|cosmetic|skincare|sunscreen)\b/i, PRODUCT_PHOTOS.skincare],
  [/\b(detergent|cleaner|bleach|dish|sponge|household|paper|tissue)\b/i, PRODUCT_PHOTOS.household],
  [/\b(frozen|ice cream|gelato|sorbet|peas)\b/i, PRODUCT_PHOTOS.frozen],
];

const CATEGORY_RULES: Array<[RegExp, string]> = [
  [/fruit|veg|produce/i, PRODUCT_PHOTOS.produce],
  [/dairy/i, PRODUCT_PHOTOS.milk],
  [/bakery|bread/i, PRODUCT_PHOTOS.bread],
  [/snack|packaged/i, PRODUCT_PHOTOS.chips],
  [/beverag|drink/i, PRODUCT_PHOTOS.juice],
  [/personal|care|cosmetic|beauty|health/i, PRODUCT_PHOTOS.skincare],
  [/household|clean|home/i, PRODUCT_PHOTOS.household],
  [/frozen/i, PRODUCT_PHOTOS.frozen],
];

export function resolveProductImage(options: {
  imageUrl?: string | null;
  name?: string | null;
  category?: string | null;
}): string {
  if (options.imageUrl && /^https?:\/\//i.test(options.imageUrl)) {
    return options.imageUrl;
  }

  const name = options.name || "";
  for (const [pattern, url] of KEYWORD_RULES) {
    if (pattern.test(name)) return url;
  }

  const category = options.category || "";
  for (const [pattern, url] of CATEGORY_RULES) {
    if (pattern.test(category)) return url;
  }

  return PRODUCT_PHOTOS.pantry;
}
