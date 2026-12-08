// What an <audio> element's buffered ranges look like after a seek ahead, as drPodder does
// on resume: play from the start for a few seconds, jump to 52:30, and report buffered
// every 2 s. Chromium keeps two ranges ([0,94],[3150,3359]); drPodder reads only
// buffered.end(0). Reports through console.error (palm-log); read with:
// palm-log -f org.webosarchive.lunacy.bufferprobe
(function () {
	var out = document.getElementById("out");
	function rec(k, v) {
		var s;
		try { s = JSON.stringify(v); } catch (e) { s = String(v); }
		out.appendChild(document.createTextNode(k + " = " + s + "\n"));
		console.error("BUFPROBE " + k + " " + s);
	}
	var url = "http://podcasts.webosarchive.org/mp3.php?aHR0cHM6Ly9wb2R0cmFjLmNvbS9wdHMvcmVkaXJlY3QubXAzL3BzY3JiLmZtL3Jzcy9wL3RyYWZmaWMub21ueS5mbS9kL2NsaXBzL2U3M2M5OThlLTZlNjAtNDMyZi04NjEwLWFlMjEwMTQwYzViMS9hOTEwMThhNC1lYTRmLTQxMzAtYmY1NS1hZTI3MDE4MGMzMjcvZGNlZmUyYzMtODgwNi00MGExLWEwMjktYjUwNDAxNjY1YWMyL2F1ZGlvLm1wMw";
	var a = new Audio(), t0 = new Date().getTime(), seeked = false, n = 0;
	function ranges() {
		var r = [], i;
		try { for (i = 0; i < a.buffered.length; i++) r.push([Math.round(a.buffered.start(i)), Math.round(a.buffered.end(i))]); }
		catch (e) { r = "THROWS " + e; }
		return r;
	}
	["loadedmetadata", "playing", "seeking", "seeked", "waiting", "stalled", "error"].forEach(function (e) {
		a.addEventListener(e, function () { rec("event." + e, { s: Math.round((new Date().getTime() - t0) / 1000), t: Math.round(a.currentTime), buf: ranges() }); }, false);
	});
	a.volume = 0.2;
	a.src = url;
	a.play();
	var timer = setInterval(function () {
		var s = Math.round((new Date().getTime() - t0) / 1000);
		rec("tick", { s: s, t: Math.round(a.currentTime), dur: Math.round(a.duration), len: a.buffered.length, buf: ranges() });
		if (!seeked && a.currentTime > 5) { seeked = true; a.currentTime = 3150; rec("seek", 3150); }
		if (++n >= 30) { clearInterval(timer); a.pause(); rec("done", ranges()); }
	}, 2000);
})();
