package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyTest {
    @Test fun parsesThousandsSeparatorsAndDecimals() = assertEquals(125050L, Money.parse("1,250.50", "PKR", "amount"))
    @Test fun parsesWholeNumbers() = assertEquals(150000L, Money.parse("1500", "USD", "amount"))
    @Test fun zeroDecimalCurrency() = assertEquals(1500L, Money.parse("1500", "JPY", "amount"))
    @Test(expected = ValidationException::class) fun rejectsTooManyDecimals() { Money.parse("10.505", "PKR", "amount") }
    @Test(expected = ValidationException::class) fun rejectsNegative() { Money.parse("-5", "PKR", "amount") }
    @Test(expected = ValidationException::class) fun rejectsText() { Money.parse("abc", "PKR", "amount") }
    @Test fun formatsMinorUnits() = assertEquals("PKR 1250.50", Money.format(125050L, "PKR"))
    @Test fun knownCurrencies() { org.junit.Assert.assertTrue(Money.isKnownCurrency("PKR")); org.junit.Assert.assertFalse(Money.isKnownCurrency("XYZ")) }
    @Test fun invoiceNumberIsPadded() = assertEquals("INV-000042", formatInvoiceNumber(42))
}
