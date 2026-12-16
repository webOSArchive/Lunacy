/**
 * The row of device silhouettes on the details page: a device an app supports is
 * in colour, one it doesn't is greyed. Each image holds both states, colour on top
 * and grey below, so the control only moves the background between them.
 *
 * `devices` is {Pre, Pixi, Pre2, Veer, Pre3, TouchPad, LuneOS}; null (flags not
 * known) hides the row rather than showing every device as unsupported.
 */
enyo.kind({
    name: "findApps.DeviceSupport",
    kind: enyo.Control,
    className: "device-support",
    layoutKind: "HFlexLayout",
    showing: false,
    published: {
        devices: null
    },
    components: [
        {name: "Pre",      className: "device-icon device-pre"},
        {name: "Pixi",     className: "device-icon device-pixi"},
        {name: "Pre2",     className: "device-icon device-pre2"},
        {name: "Veer",     className: "device-icon device-veer"},
        {name: "Pre3",     className: "device-icon device-pre3"},
        {name: "TouchPad", className: "device-icon device-touchpad", components: [
            {name: "LuneOS", className: "device-luneos"}
        ]}
    ],
    devicesChanged: function () {
        var d = this.devices;
        if (!d) {
            this.setShowing(false);
            return;
        }
        var names = ["Pre", "Pixi", "Pre2", "Veer", "Pre3", "TouchPad"];
        for (var i = 0; i < names.length; i++) {
            this.$[names[i]].addRemoveClass("device-on", !!d[names[i]]);
        }
        this.$.LuneOS.setShowing(!!d.LuneOS);
        this.setShowing(true);
    }
});
