package com.yogi.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * "Extensions" the honest way: Android WebView cannot run Chrome or Firefox add-ons, so Yogi Browser
 * runs user scripts (Greasemonkey / Tampermonkey style) and user styles, plus a few built-in ones.
 */
class UserScript(
    var id: String, var name: String, var code: String, var matches: List<String>, var excludes: List<String>,
    var runAt: String, var enabled: Boolean, var css: Boolean, var source: String, var desc: String, var version: String
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("code", code)
        .put("matches", JSONArray(matches)).put("excludes", JSONArray(excludes)).put("runAt", runAt)
        .put("enabled", enabled).put("css", css).put("source", source).put("desc", desc).put("version", version)

    private val inc by lazy { matches.map { Scripts.patternRe(it) } }
    private val exc by lazy { excludes.map { Scripts.patternRe(it) } }
    fun appliesTo(url: String): Boolean =
        inc.any { Regex(it).containsMatchIn(url) } && exc.none { Regex(it).containsMatchIn(url) }

    /** A JavaScript condition testing location.href against this script's patterns. */
    fun jsCondition(): String {
        val i = inc.joinToString(",") { "new RegExp(" + jsStr(it) + ")" }
        val e = exc.joinToString(",") { "new RegExp(" + jsStr(it) + ")" }
        return "[$i].some(function(r){return r.test(location.href)})&&![$e].some(function(r){return r.test(location.href)})"
    }

    companion object {
        fun fromJson(o: JSONObject): UserScript {
            fun list(k: String): List<String> { val a = o.optJSONArray(k) ?: JSONArray(); return (0 until a.length()).map { a.getString(it) } }
            return UserScript(o.optString("id"), o.optString("name"), o.optString("code"), list("matches"), list("excludes"),
                o.optString("runAt", "document-end"), o.optBoolean("enabled", true), o.optBoolean("css"), o.optString("source"),
                o.optString("desc"), o.optString("version"))
        }
    }
}

object Scripts {
    private lateinit var file: File
    val all = ArrayList<UserScript>()
    @Volatile var version = 0; private set
    @Volatile private var cached: String? = null
    var onChange: (() -> Unit)? = null

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "scripts.json")
        all.clear()
        try {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) all.add(UserScript.fromJson(a.getJSONObject(i)))
        } catch (_: Exception) {}
    }

    fun save() {
        val a = JSONArray()
        all.forEach { a.put(it.toJson()) }
        file.writeText(a.toString())
        invalidate()
    }

    fun toJson(): JSONArray { val a = JSONArray(); all.forEach { a.put(it.toJson()) }; return a }

    /** Settings or lists changed: rebuild the document-start script and re-apply it to open tabs. */
    fun invalidate() {
        cached = null
        version++
        ui { onChange?.invoke() }
    }

    // ------------------------------------------------------------ patterns

    private fun reEsc(s: String): String {
        val sb = StringBuilder()
        for (c in s) { if (".+?^\${}()|[]\\/".indexOf(c) >= 0) sb.append('\\'); sb.append(c) }
        return sb.toString()
    }

    /** @match / @include / domain: / url-prefix: pattern -> a regex source valid in both Java and JavaScript. */
    fun patternRe(p0: String): String {
        val p = p0.trim()
        if (p == "*" || p == "<all_urls>" || p.isEmpty()) return "^(https?|file):"
        if (p.startsWith("domain:")) return "^https?://([^/]*\\.)?" + reEsc(p.substring(7)) + "([:/?#]|$)"
        if (p.startsWith("url-prefix:")) return "^" + reEsc(p.substring(11))
        if (p.startsWith("url:")) return "^" + reEsc(p.substring(4)) + "$"
        if (p.startsWith("/") && p.endsWith("/") && p.length > 2) return p.substring(1, p.length - 1)
        val sb = StringBuilder("^")
        var s = p
        // "*://*.example.com/*": any scheme, the domain and its sub-domains
        if (s.startsWith("*://")) { sb.append("https?://"); s = s.substring(4) }
        else if (!s.contains("://") && !s.startsWith("*")) sb.append("https?://")
        if (s.startsWith("*.")) { sb.append("([^/]*\\.)?"); s = s.substring(2) }
        else { val k = s.indexOf("://*."); if (k >= 0) { sb.append(reEsc(s.substring(0, k + 3))).append("([^/]*\\.)?"); s = s.substring(k + 5) } }
        for (c in s) if (c == '*') sb.append(".*") else sb.append(reEsc(c.toString()))
        // a bare host pattern like "https://example.com" should still match its pages
        if (!p.endsWith("*") && p.count { it == '/' } <= 2) sb.append("([:/?#]|$)") else if (!p.endsWith("*")) sb.append("$")
        return sb.toString()
    }

    // ------------------------------------------------------------ parsing

    /** Reads a ==UserScript== / ==UserStyle== header, or a plain CSS file with @-moz-document sections. */
    fun parse(text: String, source: String): UserScript? {
        val isCss = source.lowercase(Locale.US).let { it.endsWith(".css") || it.endsWith(".user.css") } || text.contains("==UserStyle==")
        val meta = HashMap<String, ArrayList<String>>()
        val h = Regex("==User(Script|Style)==([\\s\\S]*?)==/User(Script|Style)==").find(text)
        if (h != null) {
            for (line in h.groupValues[2].lines()) {
                val m = Regex("^\\s*(?://|\\*)?\\s*@([\\w:-]+)\\s*(.*)$").find(line) ?: continue
                meta.getOrPut(m.groupValues[1]) { ArrayList() }.add(m.groupValues[2].trim())
            }
        } else if (!isCss) return null
        val name = meta["name"]?.firstOrNull() ?: source.substringAfterLast('/').substringBefore('?').ifEmpty { "Script" }
        val matches = ArrayList<String>()
        meta["match"]?.let { matches.addAll(it) }
        meta["include"]?.let { matches.addAll(it) }
        val excludes = ArrayList<String>()
        meta["exclude"]?.let { excludes.addAll(it) }
        meta["exclude-match"]?.let { excludes.addAll(it) }
        var code = text
        if (isCss) {
            val (body, pats) = mozDocument(text)
            code = body
            matches.addAll(pats)
        }
        if (matches.isEmpty()) matches.add("*")
        val runAt = meta["run-at"]?.firstOrNull() ?: if (isCss) "document-start" else "document-end"
        return UserScript(
            System.currentTimeMillis().toString(36), name, code, matches, excludes, runAt, true, isCss, source,
            meta["description"]?.firstOrNull() ?: "", meta["version"]?.firstOrNull() ?: ""
        )
    }

    /** Unwraps "@-moz-document domain("x") { ... }" blocks into plain CSS plus site patterns. */
    private fun mozDocument(css: String): Pair<String, List<String>> {
        val pats = ArrayList<String>()
        val out = StringBuilder()
        var i = 0
        var found = false
        while (true) {
            val k = css.indexOf("@-moz-document", i)
            if (k < 0) { if (!found) out.append(css.substring(i)); break }
            found = true
            val open = css.indexOf('{', k)
            if (open < 0) break
            val cond = css.substring(k + 14, open)
            for (m in Regex("(domain|url-prefix|url|regexp)\\(\\s*['\"]?([^'\")]*)['\"]?\\s*\\)").findAll(cond)) {
                val v = m.groupValues[2]
                when (m.groupValues[1]) {
                    "domain" -> pats.add("domain:$v")
                    "url-prefix" -> pats.add("url-prefix:$v")
                    "url" -> pats.add("url:$v")
                    "regexp" -> pats.add("/" + v.replace("\\\\", "\\") + "/")
                }
            }
            var depth = 1; var j = open + 1
            while (j < css.length && depth > 0) { if (css[j] == '{') depth++ else if (css[j] == '}') depth--; j++ }
            out.append(css.substring(open + 1, (j - 1).coerceAtLeast(open + 1))).append('\n')
            i = j
        }
        return out.toString() to pats
    }

    fun install(s: UserScript) {
        val old = all.indexOfFirst { it.source.isNotEmpty() && it.source == s.source || it.name == s.name }
        if (old >= 0) { s.id = all[old].id; all[old] = s } else all.add(s)
        save()
    }

    // ------------------------------------------------------------ the document-start script

    private fun gmShim(s: UserScript): String {
        val key = jsStr("yogi_gm_" + s.id + "_")
        return "var GM_info={script:{name:" + jsStr(s.name) + ",version:" + jsStr(s.version) + "}},unsafeWindow=window;" +
            "function GM_addStyle(c){var e=document.createElement('style');e.textContent=c;(document.head||document.documentElement).appendChild(e);return e}" +
            "function GM_getValue(k,d){try{var v=localStorage.getItem($key+k);return v===null?d:JSON.parse(v)}catch(e){return d}}" +
            "function GM_setValue(k,v){try{localStorage.setItem($key+k,JSON.stringify(v))}catch(e){}}" +
            "function GM_deleteValue(k){try{localStorage.removeItem($key+k)}catch(e){}}" +
            "function GM_openInTab(u){window.open(u,'_blank')}function GM_setClipboard(t){try{navigator.clipboard.writeText(t)}catch(e){}}" +
            "function GM_log(m){console.log(m)}var GM={info:GM_info,getValue:function(k,d){return Promise.resolve(GM_getValue(k,d))},setValue:function(k,v){GM_setValue(k,v);return Promise.resolve()},addStyle:GM_addStyle,openInTab:GM_openInTab};"
    }

    /** One user script, wrapped so it only runs on its pages and can't break the others. */
    fun wrap(s: UserScript): String =
        if (s.css) "if(" + s.jsCondition() + ")__yogiCss(" + jsStr(s.code) + ",'yogi-us-" + s.id + "');"
        else "if(" + s.jsCondition() + "){try{(function(){" + gmShim(s) + "\n" + s.code + "\n})()}catch(e){console.error('Yogi user script " + s.name.replace("'", "") + "',e)}}"

    /** The script injected before any page script runs, in every frame. */
    fun startScript(): String {
        cached?.let { return it }
        val off = JSONArray(Sites.shieldOffHosts())
        val sb = StringBuilder()
        sb.append("(function(){if(window.__yogi)return;window.__yogi=1;var H=location.hostname,TOP=window.top===window;")
        sb.append("var OFF=").append(off.toString()).append(";var SH=OFF.indexOf(H)<0&&OFF.indexOf(H.replace(/^www\\./,''))<0;")
        sb.append(CSS_HELPER)
        if (Store.bool("gpc", true)) sb.append(GPC_JS)
        if (Store.bool("fingerprint", true)) sb.append("if(SH){").append(FP_JS).append("}")
        if (Store.bool("shields", true) && Store.bool("cosmetic", true) && Blocker.genericCss.isNotEmpty())
            sb.append("if(SH&&TOP&&!/(^|\\.)youtube\\.com$/.test(H))__yogiCss(").append(jsStr(Blocker.genericCss)).append(",'yogi-hide');")
        if (Store.bool("darkPages", false)) sb.append("__yogiCss(").append(jsStr(DARK_CSS)).append(",'yogi-dark');")
        if (Store.bool("forceZoom", true)) sb.append(ZOOM_JS)
        if (Store.bool("bgPlay", true)) sb.append(BG_JS)
        sb.append(MEDIA_JS)
        if (Store.bool("ytAds", true) || Store.bool("sponsor", true)) {
            sb.append("if(/(^|\\.)youtube\\.com$/.test(H)&&TOP){var YT_ADS=").append(Store.bool("ytAds", true) && Store.bool("shields", true))
                .append("&&SH,YT_SB=").append(Store.bool("sponsor", true)).append(",YT_RATE=").append(Store.str("ytRate", "1").toDoubleOrNull() ?: 1.0)
                .append(";").append(YouTube.JS).append("}")
        }
        if (Store.bool("easyTap", false)) sb.append("if(TOP)__yogiCss(").append(jsStr(EASY_TAP_CSS)).append(",'yogi-tap');")
        if (Store.bool("easyRead", false)) sb.append("if(TOP)__yogiCss(").append(jsStr(EASY_READ_CSS)).append(",'yogi-read');")
        if (Store.bool("calm", false)) sb.append("__yogiCss(").append(jsStr(CALM_CSS)).append(",'yogi-calm');")
        if (Store.bool("gray", false)) sb.append("if(TOP)__yogiCss('html{filter:grayscale(1)!important}','yogi-gray');")
        if (Store.bool("copyUnlock", false)) sb.append(COPY_JS)
        if (Store.bool("stickyOff", false)) sb.append(STICKY_JS)
        val muted = JSONArray(Sites.mutedHosts())
        if (muted.length() > 0) sb.append("if(").append(muted.toString()).append(".indexOf(H.replace(/^www[.]/,''))>=0)document.addEventListener('play',function(e){try{e.target.muted=true}catch(x){}},true);")
        for (s in all) if (s.enabled && (s.css || s.runAt == "document-start")) sb.append(wrap(s))
        sb.append("})();")
        return sb.toString().also { cached = it }
    }

    /** Scripts that wait for the page to load (run from onPageFinished). */
    fun endScripts(url: String): List<String> =
        all.filter { it.enabled && !it.css && it.runAt != "document-start" && it.appliesTo(url) }.map { wrap(it) }

    // ------------------------------------------------------------ built-in snippets

    private const val CSS_HELPER = "function __yogiCss(c,id){if(id&&document.getElementById(id))return;function go(){var r=document.head||document.documentElement;if(!r)return false;" +
        "var s=document.createElement('style');s.textContent=c;if(id)s.id=id;r.appendChild(s);return true}" +
        "if(!go()){var o=new MutationObserver(function(){if(go())o.disconnect()});o.observe(document,{childList:true,subtree:true})}}window.__yogiCss=__yogiCss;"

    private const val GPC_JS = "try{Object.defineProperty(Navigator.prototype,'globalPrivacyControl',{get:function(){return true},configurable:true});" +
        "Object.defineProperty(Navigator.prototype,'doNotTrack',{get:function(){return '1'},configurable:true})}catch(e){}"

    /** Fingerprinting basics: tiny random noise on canvas reads, hide battery, round hardware numbers. */
    private const val FP_JS = "try{var SEED=1+((Math.random()*90)|0);var gid=CanvasRenderingContext2D.prototype.getImageData;" +
        "function noise(d){for(var i=SEED*4;i<d.data.length;i+=389)d.data[i]=d.data[i]^1;return d}" +
        "CanvasRenderingContext2D.prototype.getImageData=function(){return noise(gid.apply(this,arguments))};" +
        "var tdu=HTMLCanvasElement.prototype.toDataURL,tbl=HTMLCanvasElement.prototype.toBlob;" +
        "function farble(c){try{if(c.width*c.height>0&&c.width*c.height<=400000&&c.__ctx2d){var x=c.__ctx2d;x.putImageData(noise(gid.call(x,0,0,c.width,c.height)),0,0)}}catch(e){}}" +
        "var gc=HTMLCanvasElement.prototype.getContext;HTMLCanvasElement.prototype.getContext=function(t){var x=gc.apply(this,arguments);if(x&&t==='2d')this.__ctx2d=x;return x};" +
        "HTMLCanvasElement.prototype.toDataURL=function(){farble(this);return tdu.apply(this,arguments)};" +
        "if(tbl)HTMLCanvasElement.prototype.toBlob=function(){farble(this);return tbl.apply(this,arguments)};" +
        "if(navigator.getBattery)Object.defineProperty(Navigator.prototype,'getBattery',{value:undefined,configurable:true});" +
        "Object.defineProperty(Navigator.prototype,'hardwareConcurrency',{get:function(){return 4},configurable:true});" +
        "if('deviceMemory' in navigator)Object.defineProperty(Navigator.prototype,'deviceMemory',{get:function(){return 4},configurable:true})}catch(e){}" +
        // WebGL: report a generic graphics chip instead of the real one
        "try{[window.WebGLRenderingContext,window.WebGL2RenderingContext].forEach(function(G){if(!G)return;var gp=G.prototype.getParameter;" +
        "G.prototype.getParameter=function(p){if(p===37445)return 'Google Inc.';if(p===37446)return 'ANGLE (Generic GPU)';return gp.apply(this,arguments)}})}catch(e){}" +
        // Web Audio: tiny random noise so audio fingerprints don't match across sites and visits
        "try{if(window.AudioBuffer){var gcd=AudioBuffer.prototype.getChannelData;AudioBuffer.prototype.getChannelData=function(){var d=gcd.apply(this,arguments);" +
        "if(!d.__y){d.__y=1;for(var i=SEED;i<d.length;i+=211)d[i]=d[i]+(Math.random()-0.5)*1e-7}return d}}" +
        "if(window.AnalyserNode){var gff=AnalyserNode.prototype.getFloatFrequencyData;AnalyserNode.prototype.getFloatFrequencyData=function(a){gff.apply(this,arguments);" +
        "for(var i=SEED;i<a.length;i+=97)a[i]=a[i]+(Math.random()-0.5)*0.1}}}catch(e){}"

    const val DARK_CSS = "html{background:#111!important;filter:invert(.9) hue-rotate(180deg)!important}" +
        "img,video,picture,canvas,iframe,embed,object,svg image,[style*='background-image']{filter:invert(1) hue-rotate(180deg)!important}"

    /** Lets you pinch-zoom on every site, even ones that try to stop it. */
    private const val ZOOM_JS = "if(TOP)document.addEventListener('DOMContentLoaded',function(){var m=document.querySelector('meta[name=viewport]');" +
        "if(m)m.content=m.content.replace(/user-scalable\\s*=\\s*(no|0)/i,'user-scalable=yes').replace(/maximum-scale\\s*=\\s*[\\d.]+/i,'maximum-scale=10')});"

    /** Keeps videos playing when you switch apps (pages think they are still visible). */
    private const val BG_JS = "try{Object.defineProperty(Document.prototype,'hidden',{get:function(){return false},configurable:true});" +
        "Object.defineProperty(Document.prototype,'visibilityState',{get:function(){return 'visible'},configurable:true});" +
        "document.addEventListener('visibilitychange',function(e){e.stopImmediatePropagation()},true);" +
        "window.addEventListener('pagehide',function(e){},true)}catch(e){}"

    /** Tells the app when audio or video plays (for background play and picture-in-picture). */
    private const val MEDIA_JS = "if(window.YogiBridge){document.addEventListener('play',function(e){try{YogiBridge.media(true,e.target.tagName==='VIDEO')}catch(x){}},true);" +
        "document.addEventListener('pause',function(e){try{var any=false;document.querySelectorAll('video,audio').forEach(function(v){if(!v.paused)any=true});if(!any)YogiBridge.media(false,false)}catch(x){}},true)}"

    /** Reader view: finds the article and returns it as plain blocks (no page HTML or scripts kept). */
    const val READER_JS = "(function(){var ps=document.querySelectorAll('p,pre'),m=new Map(),best=null,bs=0;" +
        "ps.forEach(function(p){var t=(p.innerText||'').trim().length;if(t<30)return;var e=p.parentElement;if(!e)return;var s=(m.get(e)||0)+t;m.set(e,s);if(s>bs){bs=s;best=e}" +
        "var g=e.parentElement;if(g){var s2=(m.get(g)||0)+t*0.6;m.set(g,s2);if(s2>bs){bs=s2;best=g}}});" +
        "var a=document.querySelector('article');if(a&&(!best||a.contains(best)||(a.innerText||'').length>bs))best=a;if(!best)return null;" +
        "var out=[],els=best.querySelectorAll('h1,h2,h3,h4,p,li,blockquote,pre,img,figcaption');" +
        "for(var i=0;i<els.length&&out.length<1500;i++){var el=els[i],tn=el.tagName;" +
        "if(tn!=='IMG'&&el.parentElement&&el.parentElement.closest('p,li,blockquote,pre')&&best.contains(el.parentElement.closest('p,li,blockquote,pre')))continue;" +
        "if(tn==='IMG'){var src=el.currentSrc||el.src;if(src&&src.indexOf('data:')!==0&&(el.naturalWidth||el.width||300)>=120)out.push({t:'i',v:src,a:el.alt||''});continue}" +
        "var tx=(el.innerText||'').trim();if(!tx)continue;out.push({t:/^H/.test(tn)?'h':tn==='LI'?'l':tn==='PRE'?'c':tn==='BLOCKQUOTE'?'q':'p',v:tx})}" +
        "var h1=document.querySelector('h1');return JSON.stringify({title:(h1&&h1.innerText.trim())||document.title,site:location.hostname,blocks:out})})()"

    fun speedJs(rate: Double): String =
        "(function(){window.__yogiRate=$rate;var n=0;document.querySelectorAll('video,audio').forEach(function(v){v.playbackRate=$rate;n++});" +
            "document.querySelectorAll('iframe').forEach(function(f){try{f.contentDocument.querySelectorAll('video,audio').forEach(function(v){v.playbackRate=$rate;n++})}catch(e){}});return n})()"

    /** Size of the video shown full screen (for smart rotation). */
    const val VIDEO_DIMS_JS = "(function(){var f=document.fullscreenElement||document.webkitFullscreenElement;" +
        "var v=f&&(f.tagName==='VIDEO'?f:f.querySelector('video'));if(!v){var a=[].slice.call(document.querySelectorAll('video')).filter(function(x){return !x.paused});" +
        "v=a[0]||document.querySelector('video')}return v&&v.videoWidth?v.videoWidth+'x'+v.videoHeight:''})()"

    /** Easy tap: bigger, better spaced links and buttons. */
    private const val EASY_TAP_CSS = "button,[role=button],input[type=submit],input[type=button],select{min-height:44px!important;min-width:44px!important}" +
        "p a,li a,td a,nav a{display:inline-block;padding:6px 2px!important;margin:2px 0!important}input[type=checkbox],input[type=radio]{transform:scale(1.4);margin:8px!important}"

    /** Easy read: calmer spacing and a plain, clear font. */
    private const val EASY_READ_CSS = "p,li,dd,dt,td,blockquote,article,section{line-height:1.65!important;letter-spacing:.01em!important;word-spacing:.05em!important;" +
        "font-family:Roboto,'Noto Sans',Arial,sans-serif!important}p,li,dd{font-size:max(1em,17px)!important}"

    /** Calm: no animations or moving effects. */
    private const val CALM_CSS = "*,*::before,*::after{animation:none!important;transition:none!important;scroll-behavior:auto!important}marquee{display:none!important}"

    /** Copy unlock: lets you select and copy text on sites that block it. */
    private const val COPY_JS = "__yogiCss('*{-webkit-user-select:text!important;user-select:text!important}','yogi-copy');" +
        "['copy','cut','contextmenu','selectstart','dragstart'].forEach(function(n){window.addEventListener(n,function(e){e.stopPropagation()},true)});"

    /** Removes bars stuck to the top or bottom of the screen (but keeps full-screen dialogs). */
    private const val STICKY_JS = "if(TOP){var __ys=function(){try{var vh=window.innerHeight;document.querySelectorAll('body *').forEach(function(el){" +
        "var cs=getComputedStyle(el);if((cs.position==='fixed'||cs.position==='sticky')&&el.offsetHeight<vh*0.35&&el.tagName!=='VIDEO'){" +
        "el.style.setProperty('position','relative','important');el.style.setProperty('top','auto','important');el.style.setProperty('bottom','auto','important')}})}catch(e){}};" +
        "window.addEventListener('load',function(){__ys();setTimeout(__ys,2000);setTimeout(__ys,6000)})}"

    const val PAUSE_JS = "document.querySelectorAll('video,audio').forEach(function(v){v.pause()})"
    const val PLAY_JS = "(function(){var v=document.querySelector('video')||document.querySelector('audio');if(v)v.play()})()"

    /** Picture-in-picture: make the playing video fill the (small) window. */
    const val PIP_ON = "(function(){var v=[].slice.call(document.querySelectorAll('video')).filter(function(x){return !x.paused})[0]||document.querySelector('video');" +
        "if(!v)return;v.setAttribute('data-yogi-pip','1');__yogiCss(\"[data-yogi-pip]{position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;" +
        "max-width:none!important;max-height:none!important;z-index:2147483647!important;background:#000!important;object-fit:contain!important;transform:none!important}" +
        "html,body{overflow:hidden!important}\",'yogi-pip')})()"
    const val PIP_OFF = "(function(){var s=document.getElementById('yogi-pip');if(s)s.remove();document.querySelectorAll('[data-yogi-pip]').forEach(function(v){v.removeAttribute('data-yogi-pip')})})()"

    fun darkToggleJs(on: Boolean): String =
        if (on) "window.__yogiCss&&__yogiCss(" + jsStr(DARK_CSS) + ",'yogi-dark')"
        else "(function(){var s=document.getElementById('yogi-dark');if(s)s.remove()})()"
}
