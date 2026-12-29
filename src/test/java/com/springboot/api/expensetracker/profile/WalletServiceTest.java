package com.springboot.api.expensetracker.profile;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

import static com.springboot.api.expensetracker.profile.WalletService.Chain.*;
import static org.junit.jupiter.api.Assertions.*;

class WalletServiceTest {

    @Test
    void addressesAreCheckedPerChain() {
        assertTrue(BITCOIN.validAddress("bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh"));
        assertTrue(BITCOIN.validAddress("1BoatSLRHtKNngkdXEeobR76b53LETtpyT"));
        assertFalse(BITCOIN.validAddress("0x52908400098527886E0F7030069857D2E4169EE7"));
        assertTrue(EVM.validAddress("0x52908400098527886E0F7030069857D2E4169EE7"));
        assertFalse(EVM.validAddress("0x5290"));
        assertTrue(SOLANA.validAddress("So11111111111111111111111111111111111111112"));
        assertTrue(LITECOIN.validAddress("ltc1qg82tdfs8wzpfkx9wa4s3lh0nlw8l3ejcxlq7wq"));
        assertTrue(DOGECOIN.validAddress("DH5yaieqoZN36fDVciNyRueRGvGLR3mr7L"));
        assertTrue(XRP.validAddress("rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh"));
        assertTrue(TRON.validAddress("TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t"));
        assertFalse(TRON.validAddress("0x52908400098527886E0F7030069857D2E4169EE7"));
        assertEquals(EVM, parse("evm").orElseThrow());
        assertTrue(parse("moon").isEmpty());
    }

    @Test
    void readsChainNumbers() {
        assertEquals(new BigInteger("1000000000000000000"), WalletService.hex("0xde0b6b3a7640000"));
        assertNull(WalletService.hex("12"));
        assertEquals(0, new BigDecimal("1.5").compareTo(WalletService.scale(new BigInteger("150000000"), 8)));
        assertEquals(21, WalletService.ERC20.size());
    }
}
