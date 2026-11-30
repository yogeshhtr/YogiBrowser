package com.yogi.browser

import org.json.JSONArray
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * YouTube in the browser: ads pruned from the player data, leftovers skipped, sponsor segments skipped
 * with the open SponsorBlock database (sponsor.ajay.app, data CC BY-NC-SA 4.0). No downloading.
 */
object YouTube {
    val categories = listOf(
        "sponsor" to "Sponsors", "selfpromo" to "Self promotion", "interaction" to "Like / subscribe reminders",
        "intro" to "Intros", "outro" to "End cards", "preview" to "Previews / recaps", "music_offtopic" to "Non-music parts of music videos"
    )

    fun enabledCats(): List<String> {
        val s = Store.str("sbCats", "sponsor,selfpromo,interaction")
        return s.split(',').filter { it.isNotBlank() }
    }

    /**
     * Fetches skip segments for [videoId]. Only the first 4 characters of the video's SHA-256 go out,
     * so SponsorBlock does not learn which video you watch.
     * Returns a JSON array of [start, end, "label"].
     */
    fun segments(videoId: String): String {
        val cats = enabledCats()
        if (cats.isEmpty() || !Regex("^[\\w-]{11}$").matches(videoId)) return "[]"
        val sha = MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray()).joinToString("") { String.format("%02x", it) }
        val catJson = JSONArray(cats).toString()
        val url = "https://sponsor.ajay.app/api/skipSegments/" + sha.substring(0, 4) + "?categories=" + URLEncoder.encode(catJson, "UTF-8")
        val out = JSONArray()
        try {
            val arr = JSONArray(Net.get(url))
            for (i in 0 until arr.length()) {
                val v = arr.getJSONObject(i)
                if (v.optString("videoID") != videoId) continue
                val segs = v.optJSONArray("segments") ?: continue
                for (j in 0 until segs.length()) {
                    val s = segs.getJSONObject(j)
                    if (s.optString("actionType", "skip") != "skip") continue
                    val se = s.getJSONArray("segment")
                    val label = categories.firstOrNull { it.first == s.optString("category") }?.second ?: "segment"
                    out.put(JSONArray().put(se.getDouble(0)).put(se.getDouble(1)).put(label))
                }
            }
        } catch (_: Exception) {}
        return out.toString()
    }

    /** Runs inside youtube.com pages (variables YT_ADS, YT_SB, YT_RATE are set before it). */
    const val JS = """
try{
var KEYS=['adPlacements','adSlots','playerAds','adBreakHeartbeatParams'];
function prune(o){try{if(o&&typeof o==='object'){for(var i=0;i<KEYS.length;i++){if(KEYS[i] in o)delete o[KEYS[i]];}
if(o.playerResponse)prune(o.playerResponse);}}catch(e){}return o;}
if(YT_ADS){
var jp=JSON.parse;JSON.parse=function(){return prune(jp.apply(this,arguments));};
var rj=Response.prototype.json;Response.prototype.json=function(){return rj.apply(this,arguments).then(prune);};
try{var ipr;Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true,get:function(){return ipr;},set:function(v){ipr=prune(v);}});}catch(e){}
__yogiCss('ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ad-slot-renderer,ytm-ad-slot-renderer,'+
'ytd-ad-slot-renderer,ytd-display-ad-renderer,ytd-promoted-sparkles-web-renderer,ytd-in-feed-ad-layout-renderer,ytm-in-feed-ad-layout-renderer,'+
'ytd-banner-promo-renderer,ytd-statement-banner-renderer,ytd-player-legacy-desktop-watch-ads-renderer,#player-ads,#masthead-ad,'+
'.ytp-ad-overlay-container,.ytp-ad-overlay-slot,ytm-mealbar-promo-renderer,ytd-mealbar-promo-renderer,ytm-paid-content-overlay-renderer,'+
'.ytp-paid-content-overlay,ytd-merch-shelf-renderer,ytm-merch-shelf-renderer{display:none!important}','yogi-yt');
}
var segs=[],cur='',skipped={},muted=false,rateFor='';
window.__yogiSeg=function(id,arr){if(id===cur){segs=arr||[];skipped={};}};
function vid(){var m=location.href.match(/[?&]v=([\w-]{11})/)||location.pathname.match(/\/(?:shorts|embed|live)\/([\w-]{11})/);return m?m[1]:'';}
function toast(t){try{var d=document.createElement('div');d.textContent=t;d.style.cssText='position:fixed;left:50%;bottom:90px;transform:translateX(-50%);'+
'background:rgba(15,118,110,.95);color:#fff;font:600 16px sans-serif;padding:10px 16px;border-radius:20px;z-index:2147483647';
document.documentElement.appendChild(d);setTimeout(function(){d.remove();},2200);}catch(e){}}
setInterval(function(){
var v=document.querySelector('video');
var id=vid();
if(id!==cur){cur=id;segs=[];skipped={};if(id&&YT_SB&&window.YogiBridge){try{YogiBridge.segments(id);}catch(e){}}}
var ad=!!document.querySelector('.ad-showing,.ad-interrupting');
if(YT_ADS){
var b=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-skip-button-container button,.ytm-skip-ad-button');
if(b)b.click();
if(v&&ad){if(!v.muted){v.muted=true;muted=true;}if(isFinite(v.duration)&&v.duration>0)v.currentTime=v.duration;}
else if(v&&muted){v.muted=false;muted=false;}
}
if(!v||ad)return;
var r=window.__yogiRate||YT_RATE;
if(id&&rateFor!==id+r){if(v.readyState>0){v.playbackRate=r;rateFor=id+r;}}
if(segs.length){var t=v.currentTime;for(var i=0;i<segs.length;i++){var s=segs[i];
if(!skipped[i]&&t>=s[0]&&t<s[1]-0.4){skipped[i]=1;v.currentTime=s[1];toast('Skipped: '+s[2]);}}}
},300);
}catch(e){}
"""
}
