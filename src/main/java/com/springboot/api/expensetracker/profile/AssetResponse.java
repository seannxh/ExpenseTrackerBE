package com.springboot.api.expensetracker.profile;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One asset. For anyone but the owner, {@link #publicView} leaves out the address and the loan details, so a shared
 * house shows its value and never where it is.
 *
 * @param equity value minus the loan; for a debt, minus what is owed
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AssetResponse(Long id, AssetType type, String name, BigDecimal value, BigDecimal equity, boolean debt,
                            AssetSource source, Boolean showOnProfile, String address, BigDecimal loanBalance,
                            BigDecimal interestRate, Integer paymentsLeft, BigDecimal monthlyPayment,
                            Integer purchaseYear, Instant valuedAt, String imageUrl, String color, Integer bedrooms,
                            BigDecimal bathrooms, Integer squareFeet, Integer loanTermYears, BigDecimal loanOriginal,
                            java.time.LocalDate loanStart, String coinId, String coinSymbol, BigDecimal quantity,
                            BigDecimal costBasis, String walletAddress, String walletChain,
                            java.util.List<WalletHoldings.Priced> holdings, String street, String unit, String city,
                            String state, String zip, Instant photoUpdatedAt, HomeType homeType) {

    public static AssetResponse ownerView(Asset a) {
        return new AssetResponse(a.getId(), a.getType(), a.getName(), a.getValue(), equityOf(a), a.getType().isDebt(),
                a.getSource(), a.isShowOnProfile(), a.getAddress(), a.getLoanBalance(), a.getInterestRate(),
                a.getPaymentsLeft(), a.getMonthlyPayment(), a.getPurchaseYear(), a.getValuedAt(), a.getImageUrl(),
                a.getColor(), a.getBedrooms(), a.getBathrooms(), a.getSquareFeet(), a.getLoanTermYears(),
                a.getLoanOriginal(), a.getLoanStart(), a.getCoinId(), a.getCoinSymbol(), a.getQuantity(), a.getCostBasis(),
                a.getWalletAddress(), a.getWalletChain(), WalletHoldings.read(a.getWalletHoldings()), a.getStreet(),
                a.getUnit(), a.getCity(), a.getState(), a.getZip(), a.getPhotoUpdatedAt(), a.getHomeType());
    }

    public static AssetResponse publicView(Asset a) {
        return new AssetResponse(a.getId(), a.getType(), a.getName(), a.getValue(), equityOf(a), a.getType().isDebt(),
                null, null, null, null, null, null, null, a.getPurchaseYear(), null, a.getImageUrl(), a.getColor(),
                a.getBedrooms(), a.getBathrooms(), a.getSquareFeet(), null, null, null,
                a.getCoinId(), a.getCoinSymbol(), null, null, null, null, null, null, null, null, null, null, a.getPhotoUpdatedAt(), a.getHomeType());
    }

    /** What the asset adds to net worth: negative for a debt. */
    static BigDecimal equityOf(Asset a) {
        if (a.getType().isDebt()) {
            return a.getValue().negate();
        }
        return a.getLoanBalance() == null ? a.getValue() : a.getValue().subtract(a.getLoanBalance());
    }
}
