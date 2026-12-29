package com.springboot.api.expensetracker.profile;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param owned    what everything is worth
 * @param owed     loans against homes and cars, plus credit cards and other debts
 * @param netWorth owned minus owed
 */
public record NetWorthResponse(BigDecimal owned, BigDecimal owed, BigDecimal netWorth, List<AssetResponse> assets) {
}
