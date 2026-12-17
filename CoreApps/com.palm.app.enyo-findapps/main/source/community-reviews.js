// community-reviews.js
// Ratings and reviews written by signed-in webOS Community Accounts.
// Must load AFTER build.js and archive-patch.js (see main/depends.js).
//
// Reading reviews is archive-patch.js's getAppReviewsList (getMuseumReviews.php).
// This file is the write side: findApps.Details.MyReview is HP's own review form,
// re-pointed at the catalog service's reviews.php instead of HP's dead servers.
//
//   - Only a device signed in to a webOS Account can rate. The account token comes
//     from palm://com.palm.accountservices/getAccountToken, the same call webOS
//     apps use for cloud storage, and goes to the service as
//     "Authorization: PalmAuth token=<token>".
//   - No "must have the app installed" gate: the catalog doesn't reliably know
//     what a device has, and the app may be on another of the person's devices.
//   - The published name comes from the account's display name, never typed in.
//     No anonymous option (the service still accepts nameStyle "anonymous"; the UI doesn't offer it).
//   - Picking fewer than 3 stars on a community-made (Post-Shutdown) app asks
//     "are you sure?" first. This is UI-only; the service accepts 1-5.

(function () {
    "use strict";

    if (!window.findApps || !findApps.Details || !findApps.Details.MyReview) {
        return;
    }

    // Client URLs stay HTTP so unpatched legacy devices can reach them.
    var API_BASE   = "http://appcatalog.webosarchive.org/WebService/";
    var TIMEOUT_MS = 20000;

    // -----------------------------------------------------------------------
    // Account + service access
    // -----------------------------------------------------------------------
    var _token = null;      // device account token, cached for this launch
    var _names = null;      // {full, initial}: the names the account publishes under (from getMyReview)

    function err(code, message, status) {
        return {code: code, message: message || code, status: status || 0};
    }

    // cb(err, token). err.code "no_account" when no one is signed in on the device.
    function getToken(cb) {
        if (_token) { return cb(null, _token); }
        if (typeof PalmServiceBridge === "undefined") {
            return cb(err("no_account", "Not running on webOS"));
        }
        var done = false;
        function finish(e, t) { if (!done) { done = true; cb(e, t); } }
        try {
            var bridge = new PalmServiceBridge();
            bridge.onservicecallback = function (msg) {
                var p = null;
                try { p = JSON.parse(msg); } catch (e) { /* fall through */ }
                var t = p && (p.token || p.accountToken ||
                              (p.AuthenticateInfoEx && p.AuthenticateInfoEx.token));
                if (!t) { return finish(err("no_account", "No webOS Account signed in")); }
                _token = t;
                finish(null, t);
            };
            bridge.call("palm://com.palm.accountservices/getAccountToken", "{}");
            setTimeout(function () { finish(err("no_account", "Account service did not answer")); }, 8000);
        } catch (e) {
            finish(err("no_account", String(e)));
        }
    }

    // One XHR with the account token. cb(err, json). A 401 drops the cached token.
    function call(method, endpoint, params, body, cb) {
        getToken(function (e, token) {
            if (e) { return cb(e); }
            var q = "?m=" + encodeURIComponent(endpoint);
            for (var k in params) {
                if (params.hasOwnProperty(k)) { q += "&" + k + "=" + encodeURIComponent(params[k]); }
            }
            var xhr = new XMLHttpRequest();
            var finished = false;
            function finish(e2, json) { if (!finished) { finished = true; clearTimeout(timer); cb(e2, json); } }
            var timer = setTimeout(function () {
                try { xhr.abort(); } catch (x) { /* ignore */ }
                finish(err("timeout", "The request timed out"));
            }, TIMEOUT_MS);
            xhr.open(method, API_BASE + "reviews.php" + q, true);
            xhr.setRequestHeader("Authorization", "PalmAuth token=" + token);
            if (body) { xhr.setRequestHeader("Content-Type", "application/json"); }
            xhr.onload = function () {
                var json = null;
                try { json = JSON.parse(xhr.responseText); } catch (x) { /* non-JSON */ }
                if (xhr.status >= 200 && xhr.status < 300 && json) { return finish(null, json); }
                if (xhr.status === 401) { _token = null; _names = null; }
                finish(err((json && json.error) || "http_" + xhr.status,
                           (json && json.message) || "Request failed", xhr.status));
            };
            xhr.onerror = function () { finish(err("network", "Could not reach the catalog")); };
            xhr.send(body ? JSON.stringify(body) : null);
        });
    }

    var Community = {
        getMine: function (appId, cb) {
            call("GET", "getMyReview", {app_id: appId}, null, cb);
        },
        submit: function (appId, score, comment, nameStyle, locale, cb) {
            call("POST", "submitReview", {}, {
                app_id: appId, score: score, comment: comment,
                nameStyle: nameStyle, locale: locale
            }, cb);
        }
    };
    window.CommunityReviews = Community;

    // The numeric catalog id, the same way getAppReviewsList resolves it.
    function numericId(appDetails) {
        var pkg = String(appDetails.packageid || "");
        var id  = String(appDetails.appid || "");
        return /^\d+$/.test(pkg) ? pkg : /^\d+$/.test(id) ? id : pkg || id;
    }

    // -----------------------------------------------------------------------
    // findApps.Details.MyReview
    // -----------------------------------------------------------------------
    var P = findApps.Details.MyReview.prototype;

    // A confirm popup for low ratings, added alongside HP's own components.
    var _origCreate = P.create;
    P.create = function () {
        _origCreate.apply(this, arguments);
        this.createComponent({
            name: "lowRatingPrompt",
            kind: "Popup",
            scrim: true,
            owner: this,
            components: [{
                content: $L("Are you sure?"),
                className: "enyo-item enyo-first",
                style: "padding: 12px"
            }, {
                content: $L("This app was made by a fellow community member. Are you sure you want to rate it that low?"),
                className: "enyo-item enyo-last",
                style: "padding: 12px; font-size: 14px"
            }, {
                layoutKind: "HFlexLayout",
                components: [{
                    kind: "Button", flex: 1, className: "enyo-button-light",
                    caption: $L("Change Rating"), onclick: "lowRatingChange"
                }, {
                    kind: "Button", flex: 1, className: "enyo-button-light",
                    caption: $L("Submit Anyway"), onclick: "lowRatingConfirm"
                }]
            }]
        });
    };

    P.lowRatingChange = function () {
        this.$.lowRatingPrompt.close();
    };
    P.lowRatingConfirm = function () {
        this.$.lowRatingPrompt.close();
        this._sendReview();
    };

    // No install gate: anyone who can load the review state sees the form.
    P.renderReviewFromModel = function (reviewDetails) {
        if (!reviewDetails) { return; }   // updateDownloadState can call before the server has answered
        if (reviewDetails.reviewed === true) {
            this.showMyReview(reviewDetails.myRatingData);
        } else {
            this.showAddReview();
        }
        this.doRenderSuccess();
    };

    // The review form's data comes from the account, not HP's getAccountInfo.
    P.accountInfoSuccess = function () { this.setNameOptions(); };
    P.accountInfoFailure = function () { this.setNameOptions(); };

    P.setNameOptions = function () {
        var n = _names || {full: "", initial: ""};
        this.fullName     = n.full;
        this.firstInitial = n.initial;
        var items = [];
        if (n.initial) { items.push({caption: n.initial, value: "firstinitial"}); }
        if (n.full && n.full !== n.initial) { items.push({caption: n.full, value: "fullname"}); }
        // No anonymous reviews (community accounts only). HP's form tests value 1 for anonymous:
        // items.push({caption: $L("Anonymous"), value: 1});
        this.$.nameSelector.setItems(items);
        this.$.nameSelector.setValue(n.initial ? "firstinitial" : "fullname");
        this.$.nameSelector.render();
    };

    function showMine(self, review, postShutdown) {
        self._signedIn     = true;
        self._postShutdown = !!postShutdown;
        if (review) {
            self.myReviewDetails = {
                reviewed: true,
                myRatingData: {
                    id: review.id, score: review.score, comment: review.comment,
                    creator: review.creator, isAnonymous: review.isAnonymous,
                    creationtime: review.created
                },
                appid: self.appDetails.appid, packageid: self.appDetails.packageid
            };
        } else {
            self.myReviewDetails = {reviewed: false, appid: self.appDetails.appid, packageid: self.appDetails.packageid};
        }
        self.oldMyReviewDetails = self.myReviewDetails;
        self.renderReviewFromModel(self.myReviewDetails);
    }

    P.getMyRatingFromServer = function () {
        var self = this;
        var appId = numericId(this.appDetails);
        Community.getMine(appId, function (e, res) {
            if (self.appDetails && numericId(self.appDetails) !== appId) { return; }  // moved on to another app
            if (e && (e.code === "no_account" || e.status === 401)) { return signedOut(self); }
            if (e) { return self.disallowAddReview(); }   // offline etc.: no review UI, like HP's
            if (res.names) { _names = res.names; }
            self.setNameOptions();
            showMine(self, res.reviewed ? res.review : null, res.postShutdown);
        });
    };

    // Not signed in: the stars still show, so the feature can be found; tapping
    // them says how to sign in.
    function signedOut(self) {
        self._signedIn = false;
        self.myReviewDetails = {reviewed: false, appid: self.appDetails.appid, packageid: self.appDetails.packageid};
        self.oldMyReviewDetails = self.myReviewDetails;
        self.renderReviewFromModel(self.myReviewDetails);
    }

    var _origDisplayReviewComment = P.displayReviewComment;
    P.displayReviewComment = function () {
        if (this._signedIn === false) {
            this.renderRatingStars(0);
            this.showAlertPopup($L("Sign In to Rate"),
                $L("Sign in to your webOS Community Account in Settings > Accounts to rate and review apps."));
            return;
        }
        return _origDisplayReviewComment.apply(this, arguments);
    };

    // HP's submit, minus HP's name plumbing, plus the low-rating check.
    P.onClickSubmitAReview = function () {
        if (!this.score || this.score < 1) {
            this.showAlertPopup($L("App Rating"), $L("Rate the Application by tapping the stars."));
            return;
        }
        if (this.score < 3 && this._postShutdown) {
            this.$.lowRatingPrompt.openAtCenter();
            return;
        }
        this._sendReview();
    };

    P._sendReview = function () {
        var comment   = enyo.string.trim(this.$.addReviewCommentInput.value || "");
        var anonymous = (this.$.nameSelector.value == 1);
        var style     = anonymous ? "anonymous" : (this.$.nameSelector.getValue() == "fullname" ? "full" : "initial");
        var prior     = this.myReviewDetails && this.myReviewDetails.myRatingData;
        this.myRatingData = {
            comment: comment,
            isAnonymous: anonymous,
            creationtime: this.formatDate(new Date()),
            score: this.score,
            creator: anonymous ? "" : (style === "full" ? this.fullName : this.firstInitial),
            id: (prior && prior.id) ? prior.id : ""
        };
        this._nameStyle = style;
        this.$.submitAReviewButton.disabled = true;
        this.$.submitAReviewButton.addClass("enyo-button-disabled");
        this.addUserRating(this.myRatingData);
    };

    P.addUserRating = function (myRatingData) {
        var self = this;
        var service = (myRatingData.id && myRatingData.id !== "") ? "updateUserRatingService" : "addUserRatingService";
        Community.submit(numericId(this.appDetails), myRatingData.score, myRatingData.comment,
            this._nameStyle || "full", enyo.g11n.currentLocale().toISOString(), function (e, res) {
                self.$.submitAReviewButton.disabled = false;
                self.$.submitAReviewButton.removeClass("enyo-button-disabled");
                if (e) { return submitFailed(self, e, service); }
                // Show the review as the service stored it (it builds the name).
                myRatingData.id           = res.review.id;
                myRatingData.creator      = res.review.creator;
                myRatingData.isAnonymous  = res.review.isAnonymous;
                myRatingData.creationtime = res.review.created || myRatingData.creationtime;
                self.handleServerResponse(null, {response: {id: res.review.id}}, null, {service: service});
            });
    };

    function submitFailed(self, e, service) {
        if (e.code === "inappropriate_language") {
            return self.showAlertPopup($L("Review Not Sent"), e.message);
        }
        if (e.status === 401 || e.code === "no_account") {
            _token = null;
            return self.showAlertPopup($L("Sign In to Rate"),
                $L("Your webOS Account sign-in has expired. Sign in again in Settings > Accounts."));
        }
        if (e.status === 429) {
            return self.showAlertPopup($L("Slow Down"), $L("You've changed a lot of reviews recently. Please try again later."));
        }
        if (e.status === 400) {
            return self.showAlertPopup($L("Review Not Sent"), e.message);
        }
        self.handleServerError(null, "", null, {service: service}, ["LOC07101"]);
    }
}());
