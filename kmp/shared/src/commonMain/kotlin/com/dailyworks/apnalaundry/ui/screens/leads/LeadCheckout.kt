package com.dailyworks.apnalaundry.ui.screens.leads

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What Razorpay Checkout said (Android: data/billing/CheckoutResult). */
sealed interface LeadCheckoutResult {
    data class Success(val paymentId: String?, val orderId: String?, val signature: String?) : LeadCheckoutResult
    /** [code] 0 = the owner closed it (Android's Checkout.PAYMENT_CANCELED); 2 = network / couldn't load. */
    data class Failure(val code: Int, val description: String? = null) : LeadCheckoutResult
}

/**
 * Razorpay Standard Checkout for a backend-created Order (POST /leads/wallet/topup or
 * /leads/:id/pay-order) — Android opens the Razorpay SDK (RazorpayCheckout.launchOrder).
 * iOS: Razorpay's web Checkout (checkout.js) in a full-screen WKWebView; its handler's
 * payment id + signature go to POST /leads/wallet/verify exactly like Android's. A lead is a
 * real-world service the owner buys (a customer's phone number), not digital content in the app.
 * Desktop: not available (the sheets say payments aren't available).
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
expect object LeadCheckout {
    val available: Boolean
    fun launchOrder(keyId: String, orderId: String, amountPaise: Int, description: String, contact: String?, onResult: (LeadCheckoutResult) -> Unit)
}

/** The page the web view loads: checkout.js opened on the order; results posted to the `rzp` message handler. */
internal fun razorpayCheckoutHtml(keyId: String, orderId: String, amountPaise: Int, description: String, contact: String?): String {
    fun js(s: String?) = if (s == null) "null" else Json.encodeToString(s).replace("</", "<\\/")
    return """<!doctype html>
<html><head><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<style>html,body{margin:0;background:#fff;font-family:-apple-system,sans-serif}</style></head>
<body>
<script>
function post(m){try{window.webkit.messageHandlers.rzp.postMessage(JSON.stringify(m));}catch(e){}}
var done=false, failed=null;
function start(){
  if(typeof Razorpay==='undefined'){post({ok:false,code:2,description:'checkout_not_loaded'});return;}
  var rzp=new Razorpay({
    key:${js(keyId)}, order_id:${js(orderId)}, amount:$amountPaise, currency:'INR',
    name:'MyLaundry', description:${js(description)},
    prefill:{contact:${js(contact)}},
    theme:{color:'#1D4ED8'},
    handler:function(r){done=true;post({ok:true,paymentId:r.razorpay_payment_id||null,orderId:r.razorpay_order_id||null,signature:r.razorpay_signature||null});},
    modal:{ondismiss:function(){if(!done)post({ok:false,code:0,description:failed});},escape:false,confirm_close:false}
  });
  rzp.on('payment.failed',function(r){failed=(r&&r.error&&r.error.description)||'failed';});
  rzp.open();
}
</script>
<script src="https://checkout.razorpay.com/v1/checkout.js" onload="start()" onerror="post({ok:false,code:2,description:'offline'})"></script>
</body></html>"""
}
