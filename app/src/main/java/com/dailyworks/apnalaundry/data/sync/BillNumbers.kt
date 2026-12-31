package com.dailyworks.apnalaundry.data.sync

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.data.LaundryRepository
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.shops.ShopDirectory
import com.dailyworks.apnalaundry.ui.Selectors
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/**
 * The bill number of a new order (1.0.31), so two phones of a shop never give the same one
 * (28 Dec 2026: #2841 to two customers):
 *  - with internet the server gives it at the save, and never gives it again;
 *  - without, this phone counts on in its own series ("B-101"; the server gave it the letter
 *    beforehand), and the number stays as it is;
 *  - a shop with one phone works it out here, as always.
 */
class BillNumbers(
    private val prefs: Prefs,
    private val api: SyncApi,
    private val shops: ShopDirectory,
    private val idPool: IdPool,
    private val repo: LaundryRepository,
) {
    /** The number for the order being saved for [custId]; [typed] = the owner wrote it, so it is that. */
    suspend fun take(custId: String, typed: String?): String {
        val shop = shops.activeId.value
        val series = prefs.billSeries(shop)
        val state = repo.stateOnce(shop)
        val here = Selectors.nextSerial(state, series.letters, series.start)
        val number = typed?.trim().orEmpty()
        // The next bill goes on from a series the owner begins (also without internet).
        val start = if (number.isNotEmpty() && Selectors.startsSeries(number, state, here, AppDate.TODAY, series.letters))
            BillStart(number, AppDate.TODAY, System.currentTimeMillis()).also { s -> prefs.setBillSeries(shop) { it.copy(start = s) } }
        else series.start
        // A typed one is only made known, so an order from an older app doesn't take it.
        if (number.isEmpty() && series.letter == null && !idPool.enabled(shop)) return here
        val given = withTimeoutOrNull(WAIT_MS) {
            runCatching {
                val unsent = shops.db(shop).orderDao().dirtyRows().filter { !it.deleted }
                    .map { BillNo(it.serialNo.ifBlank { it.id.toString() }, it.createdOn) }
                api.billNumber(BillNumberRequest(custId, AppDate.TODAY, number, here, unsent, start), shop)
            }.getOrNull()
        }
        if (given != null) prefs.setBillSeries(shop) { it.copy(letters = given.letters, start = given.start ?: it.start) }
        if (number.isNotEmpty()) return number
        if (given != null && given.serialNo.isNotBlank()) return given.serialNo
        val letter = series.letter ?: return here
        val n = maxOf(Selectors.lastOwn(state, letter), prefs.billOwn(shop, letter)) + 1
        prefs.setBillOwn(shop, letter, n)
        return "$letter-$n"
    }

    /** Says to the server (with a sync, once an hour) that this phone makes bills in [shop], and keeps its letter. */
    suspend fun checkIn(shop: String) {
        val now = System.currentTimeMillis()
        if (now - prefs.billSeries(shop).at in 0 until CHECK_IN_MS) return
        val res = runCatching { api.billPhone(prefs.deviceId(), shop) }.getOrNull() ?: return
        prefs.setBillSeries(shop) { was ->
            val start = listOfNotNull(was.start, res.start).maxByOrNull { it.at }
            BillSeries(res.letter?.takeIf { it.isNotBlank() }, res.letters, start, now)
        }
    }

    private companion object {
        const val WAIT_MS = 3_000L
        const val CHECK_IN_MS = 3_600_000L
    }
}

/**
 * What this phone knows of a shop's bill numbers: [letter] = its own series, null where it is the only phone;
 * [letters] = every phone's; [start] = the series the owner began last; [at] = when the server was asked.
 */
@Serializable
data class BillSeries(val letter: String? = null, val letters: List<String> = emptyList(), val start: BillStart? = null, val at: Long = 0L)
