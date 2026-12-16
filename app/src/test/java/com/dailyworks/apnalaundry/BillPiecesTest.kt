package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** "Total pieces" on the bill (1.0.24). */
class BillPiecesTest {
    private fun order(lines: List<OrderLine>, pieces: Int = 0) = Order(
        id = 1, custId = "c", pickup = Route.SHOP, delivery = Route.SHOP, pickupDate = AppDate.TODAY, pickupTime = "",
        deliveryDate = "", deliveryTime = "", ddAuto = false, status = OrderStatus.RECEIVED, cancelReason = "", fee = 0,
        express = false, exAmt = 0, discount = 0, pre = 0, paid = 0, doneAt = "", doneDate = "", createdOn = AppDate.TODAY,
        billSent = false, pieces = pieces, lines = lines,
    )
    private fun piece(qty: Int) = OrderLine("wi", "Wash & Iron", "Shirt", qty, 20, 20, 0.0, qty * 20)
    private fun bag(qty: Int) = OrderLine("wf", "Wash & Fold", "By weight", qty, 60, 60, 5.0, 300)

    @Test fun pieceLinesAreSummed() = assertEquals("5", BillReceipt.piecesOf(order(listOf(piece(3), piece(2)))))
    @Test fun countedBagIsIncluded() = assertEquals("7", BillReceipt.piecesOf(order(listOf(piece(3), bag(4)))))
    @Test fun uncountedBagHidesTheTotal() = assertEquals("", BillReceipt.piecesOf(order(listOf(piece(3), bag(0)))))
    @Test fun lumpBillUsesItsPieceCount() = assertEquals("12", BillReceipt.piecesOf(order(emptyList(), pieces = 12)))
    @Test fun nothingCounted() = assertEquals("", BillReceipt.piecesOf(order(emptyList())))
}
