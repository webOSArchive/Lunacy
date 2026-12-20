enyo.kind({
	name: "URLSearch",
	kind: enyo.Control,
	published: {
		url: "",
		searchPreferences: [],
		defaultSearch: "",
		loading: false
	},
	maxSearchResults: 32,
	className: "addressbar",
	events: {
		onLoad: "",
		onStopLoad: "",
		onRefresh: ""
	},
	components: [
		{name: "bookmarksService", kind: "DbService", method: "search", dbKind: "com.palm.browserbookmarks:1", onSuccess: "gotBookmarksData", onFailure: "finishShowSearchResults"},
		{name: "historyService", kind: "DbService", method: "search", dbKind: "com.palm.browserhistory:1", onSuccess: "gotHistoryData", onFailure: "finishShowSearchResults"},			
		{name: "address", kind: "AddressInput", flex: 1, hint: $L("Enter URL or search terms"),
			onInputChange: "startSearch",
			onGo: "go",
			onStop: "doStopLoad",
			onRefresh: "doRefresh"
		},
		{name: "searchPopup", kind: "Menu", lazy: false, modal: false, className: "addressbar-popup", components: [
			{name: "providersList", className: "addressbar-providerslist", kind: "VirtualRepeater", onSetupRow: "providersListGetItem", components: [
				{name: "providerItem", kind: "Item", layoutKind: "HFlexLayout", tapHighlight: true, onclick: "providerClick", components: [
					{name: "providerTitle", width: "100%", className: "addressbar-provider-title"},
					{name: "providerIcon", kind: "Image", style: "height:35px; width 35px;"}
				]}
			]},
			{name: "popDivider", kind: "Control", className: "addressbar-popup-divider", showing: false},
			{name: "resultsList", className: "addressbar-resultslist", kind: "VirtualRepeater", onSetupRow: "resultsListGetItem", components: [
				{name: "resultsItem", kind: "Item", layoutKind: "HFlexLayout", tapHighlight: true, onclick: "resultClick", components: [
					{width: "100%", components: [
						{name: "resultsTitle", className: "url-item-title enyo-text-ellipsis"},
						{name: "resultsUrl", className: "url-item-url enyo-item-ternary enyo-text-ellipsis"}
					]},
					{name: "resultsImage", className: "url-item-image", kind: "Image" , style: "height:35px; width 35px;" },
				]}
			]}
		]}
	],
	//* @protected
	defaultSearchPreferences: [{
		title: "DuckDuckGo",
		url: "https://lite.duckduckgo.com/lite/?q={$query}",
		icon: "list-icon-duckduckgo.png"
	}, {
		title: "Wikipedia",
		url: "http://en.m.wikipedia.org/wiki/Special:Search?search={$query}",
		icon: "list-icon-wikipedia.png"
	}],
	_boxSize: {},
	_searchResults: [],
	//* @protected
	rendered: function() {
		this.cacheBoxSize();
	},
	cacheBoxSize: function() {
		this._boxSize = enyo.fetchControlSize(this);
	},
	urlChanged: function() {
		this.$.address.setUrl(this.url);
	},
	startSearch: function() {
		this._value = this.$.address.getUserInput();
		if (this._value.length > 1) {
			enyo.job(this.id + "search", enyo.bind(this, "showSearchResults"), 150);
		} else {
			enyo.job.stop(this.id + "search");
			this.closeSearchPopup(true);
		}
	},
	showSearchResults: function() {
		var uri = enyo.uri.parseUri(this._value);
		if (uri.scheme && enyo.uri.isValidScheme(uri)) {
			this.$.providersList.setShowing(false);
		} else {
			this.$.providersList.render();
			this.$.providersList.setShowing(true);
		}
		this._searchResults = [];
		this.fetchSearchResults("bookmarksService", {limit:32});
	},
	finishShowSearchResults: function() {
		this.$.resultsList.render();
		var empty = !this.$.providersList.showing && this._searchResults.length == 0;
		if (!this.$.searchPopup.isOpen && this.$.address.hasFocus() && !empty) {
			var n = this.$.address.hasNode();
			var o = enyo.dom.calcNodeOffset(n);
			this.$.searchPopup.scrollIntoView(0, 0);
			this.$.searchPopup.applyStyle("width", n.offsetWidth+10 + "px");
			this.$.searchPopup.openAtControl(this.$.address, {left: -5, top: n.offsetHeight + 29});
		} else if (empty && this.$.searchPopup.isOpen) {
			this.closeSearchPopup(true);
		}
	},
	fetchSearchResults: function(inServiceName, inMixin) {
		var query = {
			where:[{prop:"searchText", op:"?", val:this._value, collate:"primary"}],
			orderBy: "_rev",
			desc:true
		};
		enyo.mixin(query, inMixin);
		this.$[inServiceName].call({query:query});
	},
	gotBookmarksData: function(inSender, inResponse) {
		// CE: history is always asked too; both lists are ranked together
		this._bookmarkResults = this._searchResults = inResponse.results || [];
		this.fetchSearchResults("historyService", {orderBy:"date", limit:200});
	},
	rankResults: function(inBookmarks, inHistory) {
		var q = String(this._value || "").toLowerCase().replace(/^\s+|\s+$/g, "")
			.replace(/^[a-z]+:\/\//, "").replace(/^www\./, "");
		var hostq = q && !/\s/.test(q), pathq = q.indexOf("/") >= 0, seen = {}, roots = {}, out = [];
		var add = function(item, bm) {
			if (!item || !item.url) { return; }
			var u = String(item.url), key = u.replace(/#.*$/, "").replace(/\/$/, "").toLowerCase();
			if (seen[key]) {
				// an older visit without the #fragment: show that one
				var o = seen[key];
				if (!bm && o.bm && u.indexOf("#") < 0 && String(o.item.url).indexOf("#") >= 0) { o.item = item; o.depth--; }
				return;
			}
			var m = /^([a-z]+:\/\/)([^\/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$/i.exec(u) || [];
			var host = (m[2] || "").toLowerCase().replace(/^www\./, "");
			var path = (m[3] || "").replace(/\/+$/, "");
			// a typed path (webosarchive/webos) is matched against host + path
			var t = pathq ? host + path.toLowerCase() : host, tier = 3;
			if (hostq && t) {
				if (t.indexOf(q) === 0) { tier = 0; }
				else if (t.indexOf("." + q) >= 0 || t.indexOf("-" + q) >= 0 || (pathq && t.indexOf("/" + q) >= 0)) { tier = 1; }
				else if (t.indexOf(q) >= 0) { tier = 2; }
			}
			var depth = (path ? path.split("/").length - 1 : 0) + (m[4] ? 1 : 0) + (m[5] ? 1 : 0);
			if (depth === 0) { roots[host] = 1; }
			out.push(seen[key] = {item: item, tier: tier, bm: bm ? 0 : 1, depth: depth, i: out.length,
				host: host, origin: (m[1] || "http://") + (m[2] || "") + "/"});
		};
		var i;
		for (i = 0; i < inBookmarks.length; i++) { add(inBookmarks[i], true); }
		for (i = 0; i < inHistory.length; i++) { add(inHistory[i], false); }
		// a host matched only through deep pages: offer the site itself too
		var n = out.length;
		for (i = 0; i < n; i++) {
			var r = out[i];
			if (r.tier < 2 && !pathq && !roots[r.host]) {
				roots[r.host] = 1;
				add({url: r.origin, title: r.origin.replace(/^[a-z]+:\/\//i, "").replace(/\/$/, "")}, false);
				out[out.length - 1].i = r.i - 0.5;
			}
		}
		out.sort(function(a, b) { return a.tier - b.tier || a.bm - b.bm || a.depth - b.depth || a.i - b.i; });
		var res = [];
		for (i = 0; i < out.length && res.length < this.maxSearchResults; i++) { res.push(out[i].item); }
		return res;
	},
	gotHistoryData: function(inSender, inResponse) {
		this._searchResults = this.rankResults(this._bookmarkResults || [], inResponse.results || []);
		if(this._searchResults.length > 0) {
			this.$.popDivider.show();
		} else {
			this.$.popDivider.hide();
		}
		this.finishShowSearchResults();
	},
	searchPreferencesChanged: function() {
		for (var i=0,s;s=this.searchPreferences[i];i++) {
			var url = s.url.replace(/\#\{searchTerms\}/, "{$query}");
			enyo.mixin(s, {url: url});
		}
	},
	defaultSearchChanged: function() {
		var sp = [];
		for (var i=0,s;s=this.searchPreferences[i];i++) {
			if (s.id === this.defaultSearch) {
				sp.unshift(s);
			} else {
				sp.push(s);
			}
		}
		this.searchPreferences = sp;
	},
	loadingChanged: function() {
		this.$.address.setLoading(this.loading);
	},
	providersListGetItem: function(inSender, inIndex) {
		if (inIndex == 0) {
			var list = this.searchPreferences;
			var provider = list[inIndex];
			if (!provider) {
				return;
			}
			// FIXME: this is a pita to have to set top-bottom item styling
			var s = inIndex == 0 ? "border-top: 0;" : (inIndex == list.length-1 ? "border-bottom: 0;" : "");
			// title
			var v = this.$.address.getUserInput();
			var t = provider.displayName + (v ? ' "' + v + '"' : "");
			this.$.providerItem.setStyle(s);
			this.$.providerTitle.setContent(t);
			this.$.providerIcon.setSrc(provider.iconFilePath);
			return true;
		}
	},
	providerClick: function(inSender, inEvent, inRowIndex) {
		var provider = this.defaultSearchPreferences[0];
		if (window.PalmSystem) {
			provider = this.searchPreferences[inRowIndex];
		}
		this.closeSearchPopup();
		this.log(this.$.address.getUserInput(true));
		this.doLoad(enyo.macroize(provider.url, {query: this.$.address.getUserInput(true)}));
	},
	resultsListGetItem: function(inSender, inIndex) {
		var item = this._searchResults[inIndex];
		if (!item) {
			return;
		}
		var s = "";
		if (inIndex == 0) s += "border-top: 0;";
		if (inIndex == this._searchResults.length - 1)  s += "border-bottom: 0;";
		this.$.resultsItem.style = s;
		var icon = item.iconFile32 || item.thumbnailFile || "images/header-icon-history.png";
		this.$.resultsImage.showing = Boolean(icon);
		this.$.resultsImage.domAttributes.src = icon;
		this.$.resultsTitle.content = enyo.string.applyFilterHighlight(item.title, this._value, "addressbar-highlight");
		this.$.resultsUrl.content = enyo.string.applyFilterHighlight(item.url, this._value, "addressbar-highlight");
		return true;
	},
	highlightResultText: function(inText) {
		var i = inText.search(new RegExp(this._value, "i"));
		if (i <=0) {
			return inText;
		}
		var l = this._value.length;
		var b = inText.slice(0, i);
		var m = inText.slice(i, i+l);
		var e = inText.slice(i+l);
		return  b + "<span class=\"addressbar-highlight\">" + m + "</span>" + e;
	},
	resultClick: function(inSender, inEvent, inRowIndex) {
		var i = this._searchResults[inRowIndex];
		this.closeSearchPopup();
		document.activeElement.blur();
		this.doLoad(i.url);
	},
	go: function(inSender, inValue) {
		var uri = enyo.uri.parseUri(inValue);
		if ((enyo.uri.isValidScheme(uri) && this.isUri(inValue, uri)) || (enyo.windowParams.allowAllSchemes && uri.scheme)) {
			this.doLoad(inValue);
		} else {
			this.providerClick(null, null, 0);
		}
		this.closeSearchPopup();
	},
	isUri: function(inText, inUri) {
		// probably a search term if there is a space
		if (inText.match(/\s/)) {
			return false;
		}
		return enyo.uri.isValidUri(inUri);
	},
	//* public
	resize: function() {
		// XXX need to handle resize manually here because the
		// search dropdown needs to match the width of the
		// address bar, and Popup doesn't have a minSize
		// setting yet
		var s = enyo.fetchControlSize(this);
		if (s.w != this._boxSize.w && this.$.searchPopup.isOpen) {
			this.$.searchPopup.close();
			this.finishShowSearchResults();
		}
		this.cacheBoxSize();
	},
	forceFocus: function() {
		this.$.address.forceFocus();
	},
	closeSearchPopup: function(inKeepFocus) {
		this.log(inKeepFocus);
		// FIXME: try to eliminate some weird transition artifact
		setTimeout(enyo.hitch(this, function() {
			if (this.$.searchPopup.isOpen) {
				this.$.searchPopup.close();
				if (!inKeepFocus) {
					document.activeElement.blur();
				}
			}
		}), 1);
	}
});
