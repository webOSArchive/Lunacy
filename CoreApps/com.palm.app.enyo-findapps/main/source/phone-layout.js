/**
 * Phone layout
 *
 * The catalog was drawn for the TouchPad: categories in a 240px column beside the
 * app list, a details page in two columns, and boxes 448-560px wide. On a phone
 * the app list was left a sliver, and Search and Bookmarks ran off the screen.
 *
 * Enyo 1.0's own rule for when panes go side by side is enyo.SlidingPane's
 * multiViewMinWidth: wider than 500px, side by side; narrower, one at a time.
 * The catalog applies it to the screen's shorter side, so a phone keeps the phone
 * layout when it is turned sideways and a tablet keeps the split when upright.
 * A square screen under 1000px across is a phone's too (Q25, Titan Pocket).
 *
 * On a phone:
 *  - the categories fill the screen; tapping one opens its apps, and the back
 *    swipe or the Categories tab returns to the list;
 *  - Search hides its column of per-category counts and shows all results;
 *  - the details page puts its two columns one above the other;
 *  - list rows, the search field and the empty-page messages fit the width.
 * The TouchPad and tablets are not changed.
 *
 * Loaded after build.js and archive-patch.js; it patches their kinds in place, as
 * archive-patch.js does.
 */
(function () {
    if (typeof findApps === "undefined" || !findApps.AppCatalog) {
        return;
    }

    // enyo.SlidingPane.multiViewMinWidth
    var MULTI_VIEW_MIN_WIDTH = 500;
    // Square and near-square screens are phones' (Q25 720x720, Titan Pocket 716x720):
    // no tablet has one, tablets are 4:3 or wider (TouchPad 1.33). From 1000px across
    // a square screen has room for the split, and the one-pane layout looks stretched.
    var SQUARE_ASPECT = 1.2;
    var SQUARE_SPLIT_WIDTH = 1000;

    var layout = findApps.PhoneLayout = {
        isPhone: false,
        _clients: [],

        // A window that has no size yet (0 x 0) is not taken for a phone.
        measure: function () {
            var w = window.innerWidth, h = window.innerHeight;
            if (!w || !h) {
                return this.isPhone;
            }
            var shortSide = Math.min(w, h), longSide = Math.max(w, h);
            return shortSide <= MULTI_VIEW_MIN_WIDTH ||
                (longSide / shortSide < SQUARE_ASPECT && shortSide < SQUARE_SPLIT_WIDTH);
        },
        update: function () {
            var phone = this.measure();
            var body = document.body;
            if (body) {
                var cls = " " + body.className + " ";
                if (phone && cls.indexOf(" fa-phone ") < 0) {
                    body.className = (body.className + " fa-phone").replace(/^\s+/, "");
                } else if (!phone && cls.indexOf(" fa-phone ") >= 0) {
                    body.className = cls.replace(" fa-phone ", " ").replace(/^\s+|\s+$/g, "");
                }
            }
            if (phone !== this.isPhone) {
                this.isPhone = phone;
                var clients = this._clients.slice();
                for (var i = 0; i < clients.length; i++) {
                    clients[i].applyPhoneLayout(phone);
                }
            }
            return phone;
        },
        attach: function (inControl) {
            if (enyo.indexOf(inControl, this._clients) < 0) {
                this._clients.push(inControl);
            }
        },
        detach: function (inControl) {
            enyo.remove(inControl, this._clients);
        }
    };
    layout.isPhone = layout.measure();

    // Adds the phone-layout hooks to a kind: it registers on create, leaves on
    // destroy, and gets applyPhoneLayout(isPhone) once it is rendered and on every
    // change between phone and tablet.
    function follow(proto) {
        var origCreate = proto.create, origRendered = proto.rendered, origDestroy = proto.destroy;
        proto.create = function () {
            origCreate.apply(this, arguments);
            layout.attach(this);
        };
        proto.rendered = function () {
            origRendered.apply(this, arguments);
            if (!this._phoneLayoutApplied) {
                this._phoneLayoutApplied = true;
                this.applyPhoneLayout(layout.update());
            }
        };
        proto.destroy = function () {
            layout.detach(this);
            origDestroy.apply(this, arguments);
        };
    }

    // -----------------------------------------------------------------------
    // Window: follow size changes, and the back gesture
    // -----------------------------------------------------------------------
    var origWinCreate = findApps.AppCatalogWindow.prototype.create;
    findApps.AppCatalogWindow.prototype.create = function () {
        layout.update();
        origWinCreate.apply(this, arguments);
        this.createComponent({kind: "ApplicationEvents", onBack: "phoneLayoutBack"});
    };
    var origWinResize = findApps.AppCatalogWindow.prototype.resizeHandler;
    findApps.AppCatalogWindow.prototype.resizeHandler = function () {
        layout.update();
        return origWinResize.apply(this, arguments);
    };

    // Back swipe (Esc in a browser): from a category's apps back to the list on a
    // phone, and from a page that shows a Back bar, as that button would.
    // Anything else is left to the system.
    findApps.AppCatalogWindow.prototype.phoneLayoutBack = function (inSender, inEvent) {
        var view = this.$.pane && this.$.pane.view;
        if (!view) {
            return false;
        }
        var browser = view.$ && view.$.browseCategories;
        if (browser && browser.phoneShowingApps) {
            browser.phoneShowCategories();
            inEvent && inEvent.preventDefault && inEvent.preventDefault();
            return true;
        }
        var backBar = view.$ && view.$.backBar;
        if (backBar && backBar.showing && !backBar.$.backButton.disabled) {
            backBar.goBack();
            inEvent && inEvent.preventDefault && inEvent.preventDefault();
            return true;
        }
        return false;
    };

    // -----------------------------------------------------------------------
    // Categories and their apps
    // -----------------------------------------------------------------------
    var AC = findApps.AppCatalog.prototype;
    AC.phoneShowingApps = false;
    follow(AC);

    AC.applyPhoneLayout = function (isPhone) {
        var cats = this.$.categories, apps = this.$.apps;
        this.$.browser.addRemoveClass("fa-phone-browser", isPhone);
        if (isPhone) {
            cats.applyStyle("width", "100%");
            this.phoneSetPane(this.phoneShowingApps);
        } else {
            this.phoneShowingApps = false;
            cats.applyStyle("width", "240px");
            cats.show();
            apps.show();
            this.$.stored_queries.parent.show();
            this.phoneRelayout();
        }
    };
    // Shows the category list (false) or the selected category's apps (true).
    AC.phoneSetPane = function (showApps) {
        this.phoneShowingApps = showApps;
        this.$.categories.setShowing(!showApps);
        this.$.apps.setShowing(showApps);
        // Recommended / Newest / Alphabetic sort the apps, not the categories.
        this.$.stored_queries.parent.setShowing(showApps);
        this.phoneRelayout();
    };
    AC.phoneShowCategories = function () {
        if (layout.isPhone) {
            this.phoneSetPane(false);
        }
    };
    // Lists drawn while hidden have no size: lay them out again once shown.
    AC.phoneRelayout = function () {
        this.resized();
        this.$.apps.refreshList();
        this.$.categories.refresh();
    };

    // A tap on a category also opens its apps on a phone. updateApps is also
    // called to refresh the list, from elsewhere; only a tap changes the pane.
    var origUpdateApps = AC.updateApps;
    AC.updateApps = function (inSender) {
        var r = origUpdateApps.apply(this, arguments);
        if (layout.isPhone && inSender === this.$.categories) {
            this.phoneSetPane(true);
        }
        return r;
    };

    // The Categories tab, tapped while a category's apps are showing, goes back to
    // the list. The tab group sends no change for the tab that is already selected.
    var origNavCreate = findApps.NavigationBar.prototype.create;
    findApps.NavigationBar.prototype.create = function () {
        origNavCreate.apply(this, arguments);
        var tabs = this.$.navigationButtons && this.$.navigationButtons.getControls();
        if (tabs && tabs[1]) {
            tabs[1].onclick = "phoneCategoriesTap";
        }
    };
    findApps.NavigationBar.prototype.phoneCategoriesTap = function () {
        if (layout.isPhone && this.selectedView === "Browser") {
            var view = findApps.ViewLibrary._container.$.BROWSER;
            view && view.$.browseCategories && view.$.browseCategories.phoneShowCategories();
        }
    };

    // -----------------------------------------------------------------------
    // List rows: the title had a fixed width for the TouchPad's portrait and
    // landscape list; on a phone it takes what is left beside the buttons.
    // -----------------------------------------------------------------------
    var origItemCreate = findApps.AppItem.prototype.create;
    findApps.AppItem.prototype.create = function () {
        origItemCreate.apply(this, arguments);
        this.$.app_title.parent.addClass("fa-item-text");
        this.$.badges.parent.addClass("fa-item-actions");
    };
    var origSetAppItem = findApps.AppItem.prototype.setAppItem;
    findApps.AppItem.prototype.setAppItem = function () {
        var r = origSetAppItem.apply(this, arguments);
        if (layout.isPhone) {
            this.$.app_title.applyStyle("width", null);
        }
        return r;
    };

    // -----------------------------------------------------------------------
    // Search
    // -----------------------------------------------------------------------
    var SA = findApps.SearchApps.prototype;
    follow(SA);
    SA.applyPhoneLayout = function (isPhone) {
        this.$.search_field.applyStyle("width", isPhone ? null : "448px");
        this.$.search_field.addRemoveClass("fa-phone-search-field", isPhone);
        // Its counts per category: on a phone the results are for all categories.
        if (isPhone && this.selectedCategoryIndex) {
            this.resetCategorySelection();
            this.$.search_field.getValue() && this.launchSearch(null, null);
        }
        this.$.search_categories.setShowing(!isPhone);
        this.$.search_result.addRemoveClass("fa-phone-search", isPhone);
        this.$.emptyInstructions.addRemoveClass("fa-phone-fit", isPhone);
        this.$.noFoundInstructions.addRemoveClass("fa-phone-fit", isPhone);
        this.listResized && this.listResized();
    };

    // -----------------------------------------------------------------------
    // Bookmarks
    // -----------------------------------------------------------------------
    var SV = findApps.SavedApps.prototype;
    follow(SV);
    SV.applyPhoneLayout = function (isPhone) {
        this.$.emptyInstructions && this.$.emptyInstructions.addRemoveClass("fa-phone-fit", isPhone);
    };

    // -----------------------------------------------------------------------
    // Details
    // -----------------------------------------------------------------------
    var DT = findApps.Details.prototype;
    follow(DT);
    DT.applyPhoneLayout = function (isPhone) {
        this.addRemoveClass("fa-phone-details", isPhone);
        this.$.detailBodyBody.addClass("fa-details-body");
        this.$.detailBodyLeft.addClass("fa-details-left");
        this.$.detailBodyRight.addClass("fa-details-right");
        this.$.deviceSupport.parent.addClass("fa-details-header");
        this.changeOrientation(findApps.ViewLibrary._container._orientation);
        this.update && this.update("resize");
    };
    // The title's width was set for the TouchPad's two orientations.
    var origChangeOrientation = DT.changeOrientation;
    DT.changeOrientation = function () {
        var r = origChangeOrientation.apply(this, arguments);
        if (layout.isPhone) {
            this.$.detailHeaderTitle.applyStyle("max-width", null);
        }
        return r;
    };
})();
