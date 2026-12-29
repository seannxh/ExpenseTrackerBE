package com.springboot.api.expensetracker.profile;

import java.math.BigDecimal;

/** A fresh home value estimate. {@code low} and {@code high} are the estimate's range, when the provider gives one. */
public record RevalueResponse(AssetResponse asset, BigDecimal previousValue, BigDecimal low, BigDecimal high) {
}
