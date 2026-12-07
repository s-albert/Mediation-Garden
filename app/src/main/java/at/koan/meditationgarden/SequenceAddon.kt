package at.koan.meditationgarden

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.android.billingclient.api.*

/** Non-consumable Google Play purchase. Ownership is refreshed from Play, never from backups. */
class SequenceAddon(private val activity: Activity) {
    companion object {
        const val PRODUCT_ID = "sequence_builder"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var closed = false
    private var connecting = false
    private var checking = false
    private var purchaseInProgress = false
    private var onUnlocked: (() -> Unit)? = null
    private val connectionActions = mutableListOf<() -> Unit>()
    private val client = BillingClient.newBuilder(activity.applicationContext)
        .setListener { result, purchases ->
            ui {
                purchaseInProgress = false
                when (result.responseCode) {
                    BillingClient.BillingResponseCode.OK -> process(purchases.orEmpty(), true)
                    BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> restore(true)
                    BillingClient.BillingResponseCode.USER_CANCELED -> onUnlocked = null
                    else -> fail("Purchase could not be completed. Please try again.")
                }
            }
        }
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()
        )
        .enableAutoServiceReconnection()
        .build()

    private fun ui(action: () -> Unit) {
        handler.post {
            if (!closed && !activity.isFinishing && !activity.isDestroyed) action()
        }
    }

    private fun message(text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    }

    private fun fail(text: String) {
        checking = false
        purchaseInProgress = false
        onUnlocked = null
        message(text)
    }

    private fun connected(action: () -> Unit) {
        if (closed) return
        if (client.isReady) {
            action()
            return
        }
        connectionActions.add(action)
        if (connecting) return
        connecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) = ui {
                connecting = false
                val actions = connectionActions.toList()
                connectionActions.clear()
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    actions.forEach { it() }
                } else {
                    fail("Google Play purchases are unavailable. Please check your connection and Play Store account.")
                }
            }

            override fun onBillingServiceDisconnected() = ui {
                connecting = false
            }
        })
    }

    /** Set to true to require a Google Play purchase before opening the Sequence Builder. */
    private val purchasesEnabled = false

    /** Check ownership before opening the paid feature. */
    fun open(action: () -> Unit) {
        if (!purchasesEnabled) {
            action()
            return
        }
        if (checking || purchaseInProgress || onUnlocked != null) return
        onUnlocked = action
        restore(false)
    }

    fun refresh() {
        if (!purchasesEnabled) return
        if (!checking && !purchaseInProgress && onUnlocked == null) restore(true, silent = true)
    }

    private fun restore(restoreOnly: Boolean, silent: Boolean = false) {
        checking = true
        connected {
            client.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder()
                    .setProductType(BillingClient.ProductType.INAPP).build()
            ) { result, purchases ->
                ui {
                    checking = false
                    if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                        if (!silent) fail("Could not check purchases. Please try again when Google Play is available.")
                        return@ui
                    }
                    val relevant = purchases.filter { PRODUCT_ID in it.products }
                    if (relevant.isNotEmpty()) {
                        process(relevant, !silent)
                    } else if (!restoreOnly) {
                        showOffer()
                    } else if (!silent) {
                        onUnlocked = null
                        message("No Sequence Builder purchase was found for this Google Play account.")
                    }
                }
            }
        }
    }

    private fun process(purchases: List<Purchase>, notify: Boolean) {
        val purchase = purchases.firstOrNull {
            PRODUCT_ID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED
        }
        if (purchase == null) {
            if (notify && purchases.any {
                    PRODUCT_ID in it.products && it.purchaseState == Purchase.PurchaseState.PENDING
                }) {
                onUnlocked = null
                message("Payment is pending. Sequence Builder unlocks when Google Play confirms payment.")
            }
            return
        }
        if (purchase.isAcknowledged) {
            unlock(notify)
        } else {
            client.acknowledgePurchase(
                AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
            ) { result ->
                ui {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        unlock(notify)
                    } else if (notify) {
                        fail("Your purchase is being confirmed. Use Restore purchase to try again.")
                    }
                }
            }
        }
    }

    private fun unlock(notify: Boolean) {
        val action = onUnlocked
        onUnlocked = null
        if (action != null) action() else if (notify) message("Sequence Builder purchase restored.")
    }

    private fun showOffer() {
        client.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(
                listOf(QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(PRODUCT_ID)
                    .setProductType(BillingClient.ProductType.INAPP).build())
            ).build()
        ) { result, details ->
            ui {
                val product = details.productDetailsList.firstOrNull { it.productId == PRODUCT_ID }
                val offer = product?.oneTimePurchaseOfferDetailsList?.firstOrNull()
                if (result.responseCode != BillingClient.BillingResponseCode.OK || product == null || offer == null) {
                    fail("Sequence Builder is not available to purchase yet. Please try again later.")
                    return@ui
                }
                AlertDialog.Builder(activity)
                    .setTitle("Sequence Builder add-on")
                        .setMessage("Combine saved duration routines into a meditation sequence. Unlock with a one-time purchase.")
                    .setNegativeButton("Not now") { _, _ -> onUnlocked = null }
                    .setNeutralButton("Restore purchase") { _, _ -> restore(true) }
                    .setPositiveButton("Buy · " + offer.formattedPrice) { _, _ ->
                        purchaseInProgress = true
                        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                            .setProductDetails(product)
                        offer.offerToken?.let { productParams.setOfferToken(it) }
                        val params = productParams.build()
                        val launchResult = client.launchBillingFlow(
                            activity, BillingFlowParams.newBuilder()
                                .setProductDetailsParamsList(listOf(params)).build()
                        )
                        if (launchResult.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                            purchaseInProgress = false
                            restore(true)
                        } else if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
                            fail("Could not open Google Play checkout. Please try again.")
                        }
                    }
                    .setOnCancelListener { onUnlocked = null }
                    .show()
            }
        }
    }

    fun close() {
        closed = true
        onUnlocked = null
        connectionActions.clear()
        handler.removeCallbacksAndMessages(null)
        client.endConnection()
    }
}
