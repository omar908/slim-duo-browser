package com.squirrelly.slimbrowser.privacy

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/** Controlled-document research only. Not a live-browser permission enforcement path. */
class DocumentStartCsp private constructor(private val handler: ScriptHandler) : AutoCloseable {
    private var closed = false
    override fun close() { if (!closed) { closed = true; handler.remove() } }

    companion object {
        fun available() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

        /** Registration must precede navigation. There is deliberately no late-injection fallback. */
        fun install(view: WebView, plans: Map<SiteKey, StrictScriptPlan>): DocumentStartCsp? {
            val source = script(plans)
            if (!available()) return null
            check(view.settings.javaScriptEnabled) { "The isolated probe requires JavaScript; browsing settings are not changed" }
            return DocumentStartCsp(WebViewCompat.addDocumentStartJavaScript(view, source, plans.keys.map { it.origin }.toSet()))
        }

        fun script(plans: Map<SiteKey, StrictScriptPlan>): String {
            require(plans.isNotEmpty() && plans.size <= 64)
            val encoded = JSONObject()
            plans.forEach { (site, plan) ->
                require(plan.unavailable == null && !plan.csp.isNullOrBlank() && plan.csp.length <= 32_768)
                encoded.put(site.origin, plan.csp)
            }
            return deliveryScript(encoded)
        }

        internal fun deliveryScript(encoded: JSONObject, ownerSelection: String = "const owner=location.origin;"): String {
            val source = """
                (function(){
                  'use strict';
                  const policies = $encoded;
                  $ownerSelection
                  if (!Object.prototype.hasOwnProperty.call(policies, owner)) return;
                  if (!(document instanceof HTMLDocument)) return;
                  if (window.__slimDocumentStartCsp) return;
                  const result = window.__slimDocumentStartCsp = {
                    installed:false, rootMissing:!document.documentElement, headMissing:!document.head,
                    readyState:document.readyState, error:null
                  };
                  let root, head, madeRoot=false, madeHead=false, meta;
                  try {
                    root=document.documentElement;
                    if (!root) { root=document.createElement('html'); document.appendChild(root); madeRoot=true; }
                    head=document.head;
                    if (!head) { head=document.createElement('head'); root.insertBefore(head,root.firstChild); madeHead=true; }
                    meta=document.createElement('meta');
                    meta.httpEquiv='Content-Security-Policy'; meta.content=policies[owner];
                    head.insertBefore(meta,head.firstChild);
                    result.installed=true;
                  } catch(e) { result.error=e.name; }
                  finally {
                    if (meta && meta.parentNode) meta.parentNode.removeChild(meta);
                    if (madeHead && head && !head.childNodes.length && head.parentNode) head.parentNode.removeChild(head);
                    if (madeRoot && root && !root.childNodes.length && root.parentNode) root.parentNode.removeChild(root);
                  }
                })();
            """.trimIndent()
            require(source.length <= 262_144) { "Document-start policy exceeds the experiment's budget" }
            return source
        }
    }
}
