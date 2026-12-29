package com.springboot.api.expensetracker.profile;

import java.math.BigDecimal;

/**
 * A fresh home value estimate. The asset's own value is unchanged; the owner can choose to use the estimate.
 *
 * @param matchedAddress the address the provider matched, so the owner can see it found the right home
 */
public record RevalueResponse(AssetResponse asset, BigDecimal estimate, BigDecimal low, BigDecimal high,
                              String matchedAddress) {
}
