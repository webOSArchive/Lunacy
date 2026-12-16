#!/bin/sh
# Populates AndroidLuna/local-assets/ from the workbench's local clones: the frameworks and the
# apps that aren't bundled. Glimpse goes to AndroidLuna/local-test-apps/ instead, which only a
# build that asks for it includes (./gradlew assembleDebug -PtestApps): it is a test app that
# users shouldn't get (codepoet). Nothing here is committed.
# See Docs/android5-setup.md and Docs/roadmap.md.
#
#   fetch-assets.sh             everything, for the Android build (the development machine)
#   fetch-assets.sh --desktop   Luna DE's part only: the frameworks and the system's files, patched,
#                               without what is built or run for Android (Node for Android, the
#                               mail and messaging engines, busybox, the PDK runtime, the test
#                               apps). It needs nothing but what get-assets-from-touchpad.sh
#                               fetches, so anyone with a TouchPad can make it.
set -e
cd "$(dirname "$0")"
HERE=$(pwd)
DESKTOP=
[ "$1" = --desktop ] && DESKTOP=1
V=${LUNACY_VENDOR:-../Workbench/vendor}
L=${LUNACY_ASSETS_OUT:-local-assets}
T=local-test-apps
# GNU's sha256sum, realpath and patch (for --follow-symlinks), by whichever name the machine has
# them: a Mac's own aren't GNU's, and Homebrew's are gsha256sum, grealpath and gpatch.
SHA256SUM=sha256sum; command -v sha256sum >/dev/null 2>&1 || SHA256SUM=gsha256sum
REALPATH=realpath; realpath -m --relative-to=/ /x >/dev/null 2>&1 || REALPATH=grealpath
PATCH=patch; patch --follow-symlinks --version >/dev/null 2>&1 || PATCH=gpatch
for tool in $SHA256SUM $REALPATH $PATCH; do
    command -v $tool >/dev/null 2>&1 || { echo "fetch-assets: needs GNU coreutils and GNU patch (no $tool); on a Mac: brew install coreutils gpatch" >&2; exit 1; }
done
[ -d $V/touchpad/enyo-0.10 ] || { echo "fetch-assets: no $V/touchpad: AndroidLuna/get-assets-from-touchpad.sh fetches it from a TouchPad (then fetch-assets.sh --desktop)" >&2; exit 1; }
if [ -n "$DESKTOP" ]; then rm -rf $L && mkdir -p $L/fw/enyo $L/apps
else rm -rf $L $T && mkdir -p $L/fw/enyo $L/apps $T/apps; fi
# Every patch this run applies, with its hash and the folder it went into, as a file the APK
# carries (assets/patches.applied). A patch that doesn't apply stops this script, so a patch
# listed here is in these assets; Workbench/apk-inventory.py holds each APK's list against
# LunaRuntimes/. Why: Mojo 0005 was committed after a fetch and reported fixed, and no build
# had it (2026-11-15).
applied() {
    echo "$($SHA256SUM < "$1" | cut -d' ' -f1)  ${1#../}  $2" >> "$HERE/$L/patches.applied"
}
# One modernized SDK for every project, no splinters (codepoet, 2026-12-10): a fix another
# project makes to the frameworks lands in webos-sdk-redux's lunacy-pending/<runtime>/ under the
# name it will take in LunaRuntimes/<runtime>/patches, and Lunacy takes it. This lists the ones
# Lunacy doesn't carry yet, from the SDK checkout beside Lunacy's (or LUNACY_SDK). A warning,
# not a failure: taking one is a rule 0 check first. See LunaRuntimes/enyo-1.0/CHANGES.md.
SDK=${LUNACY_SDK:-../../webos-sdk-redux}
sdk_pending() {
    [ -d "$SDK/lunacy-pending" ] || return 0
    waiting=
    for p in "$SDK"/lunacy-pending/*/*.patch; do
        [ -e "$p" ] || continue
        runtime=$(basename "$(dirname "$p")")
        [ -e "../LunaRuntimes/$runtime/patches/$(basename "$p")" ] || waiting="$waiting
    $runtime/$(basename "$p")"
    done
    [ -z "$waiting" ] || echo "fetch-assets: the SDK has framework fixes Lunacy doesn't carry yet (take them into LunaRuntimes/<runtime>/patches; $SDK/lunacy-pending):$waiting" >&2
}
# Enyo as the reference TouchPad has it: /usr/palm/frameworks/enyo/0.10 off the device
# (webOS CE 3.1.0), the build HP shipped, with the libraries (networkproxy among them) and the
# localized resources the Apache 2.0 release on GitHub lacks. That release is a slightly
# different build; Lunacy patched it until 2026-10-05 (LunaRuntimes/enyo-1.0/CHANGES.md).
cp -r $V/touchpad/enyo-0.10 $L/fw/enyo/1.0
# Lunacy's changes to Enyo, as diffs against the device's: LunaRuntimes/enyo-1.0/CHANGES.md says
# what each one is and why. A patch that no longer applies is a build failure, not a silent skip.
for patch in ../LunaRuntimes/enyo-1.0/patches/*.patch; do
    [ -e "$patch" ] || continue
    (cd $L/fw/enyo/1.0 && $PATCH -p1 --forward --silent --fuzz=0 --no-backup-if-mismatch --follow-symlinks < "$HERE/$patch") ||
        { echo "fetch-assets: $patch does not apply to the TouchPad's Enyo" >&2; exit 1; }
    applied "$patch" "$L/fw/enyo/1.0"
    echo "enyo: applied $(basename "$patch")"
done
# webOS CE's accounts library, which Contacts and Calendar show on first launch: the
# community enyo-accounts 1.1.1.1 as webOS CE 3.2.0 ships it: HP's name out of its wording
# ("Get started with your webOS Account:", "Synergy Services"), templates that name their own
# subtitle, and the webOS App Catalog's icon for the HP shopping bag (appcatalog-32x32/48x48),
# from the webOS CE project's system/ (Workbench/vendor/webos-ce).
cp -r $V/webos-ce/system/usr/palm/frameworks/enyo/0.10/framework/lib/accounts/. $L/fw/enyo/1.0/framework/lib/accounts/
# Lunacy's changes to CE's accounts library (LunaRuntimes/enyo-accounts/CHANGES.md): its own
# series, since the SDK takes the TouchPad's library and not this one.
for patch in ../LunaRuntimes/enyo-accounts/patches/*.patch; do
    [ -e "$patch" ] || continue
    (cd $L/fw/enyo/1.0/framework/lib/accounts && $PATCH -p1 --forward --silent --fuzz=0 --no-backup-if-mismatch < "$HERE/$patch") ||
        { echo "fetch-assets: $patch does not apply to webOS CE's accounts library" >&2; exit 1; }
    applied "$patch" "$L/fw/enyo/1.0/framework/lib/accounts"
    echo "enyo accounts: applied $(basename "$patch")"
done
cat > $L/fw/enyo/1.0/NOTICE <<'NOTICE'
Enyo 1.0 as it is on the reference TouchPad (webOS CE 3.1.0), /usr/palm/frameworks/enyo/0.10,
with Lunacy's patches (LunaRuntimes/enyo-1.0/patches in the Lunacy repository). Enyo itself is
Apache 2.0 (Hewlett-Packard; github.com/enyojs/enyo-1.0). The libraries and localized
resources HP shipped on the device and never released with the source (lib/networkproxy among
them) are Palm/HP's, distributed by Lunacy as abandonware, like Mojo. lib/accounts is the
webOS CE project's (the community enyo-accounts 1.1.1.1, with CE's strings and App Catalog icon),
with Lunacy's patches (LunaRuntimes/enyo-accounts/patches).
NOTICE
[ -n "$DESKTOP" ] || cp -r ../Workbench/apps-src/com.ingloriousapps.glimpse/usr/palm/applications/com.ingloriousapps.glimpse $T/apps/
# Palm's own settings apps that Lunacy ships (Screen & Lock, Help) are committed under
# ../CoreApps/ with their NOTICE, like Mojo and the fonts. Any others under
# Workbench/vendor/settings-apps/ are copied here for testing and stay out of the repo.
for a in $V/settings-apps/*; do
    id=$(basename "$a")
    [ -d "$a" ] && [ ! -d "../CoreApps/$id" ] && cp -r "$a" $L/apps/
done
# Records a tree's symlinks as a manifest - "link target", both relative to the tree, the
# target followed to a real file - and takes the links out. Gradle's asset merger refuses a
# symlink, and copying every link's target in its place (cp -L, as before) shipped the
# frameworks twice over: on the device version/1.0 is a link to submission/N, and Mojo's
# images and templates link into mojocommon file by file. The app server follows the manifest
# as it serves (AppServer.followLinks), and the ROM is laid down with real links
# (WebosRoot.syncRom), as the device had them.
links() {  # links <tree> <manifest>
    tree=$1; out=$2; : > "$out"
    find "$tree" -type l | sort | while read -r l; do
        rel=${l#"$tree"/}
        t=$($REALPATH -m --relative-to="$tree" "$(dirname "$l")/$(readlink "$l")")
        case $t in ../*|/*) echo "fetch-assets: link $rel -> $t leaves the tree; dropped" >&2; continue;; esac
        [ -e "$tree/$t" ] || { echo "fetch-assets: link $rel -> $t is dangling; dropped" >&2; continue; }
        echo "$rel $t" >> "$out"
    done
    find "$tree" -type l -delete
    echo "links: $(wc -l < "$out") in $tree"
}

# Mojo, from the reference TouchPad. webOS's browser had the framework compiled in, so the
# submission on disk carries only its assets and builtins/ carries the code; Lunacy serves
# both. Palm's code, shipped as abandonware like the fonts (see the NOTICE it gets).
mkdir -p $L/fw/mojo $L/fw/mojocommon
# The submission symlinks into mojocommon; links() below records those.
cp -r $V/touchpad/mojo/. $L/fw/mojo/
# mojocommon is a framework of its own beside Mojo, and the submission symlinks into it for
# shared resources and images; Lunacy serves it at its own path so those links resolve.
cp -r $V/touchpad/mojocommon/. $L/fw/mojocommon/
chmod -R u+w $L/fw/mojo $L/fw/mojocommon
# webOS CE's copy of the contacts library's prebuilt builtin, with its AppPrefs fix (the
# CE project's system/, Workbench/vendor/webos-ce), as for the framework itself below. In place
# before Lunacy's patches, which make it loadable as a script (0002): copied after them, from
# 0.7.0 until 2026-11-26, it shipped with V8's native syntax and failed to load.
cp $V/webos-ce/system/usr/palm/frameworks/mojo/builtins/palmcontactsVersion1_0.js $L/fw/mojo/builtins/
# Lunacy's changes to Mojo, as diffs against the device's own copy (LunaRuntimes/mojo/CHANGES.md).
for patch in ../LunaRuntimes/mojo/patches/*.patch; do
    [ -e "$patch" ] || continue
    (cd $L/fw/mojo && $PATCH -p1 --forward --silent --fuzz=0 --no-backup-if-mismatch --follow-symlinks < "$HERE/$patch") ||
        { echo "fetch-assets: $patch does not apply to the TouchPad's Mojo" >&2; exit 1; }
    applied "$patch" "$L/fw/mojo"
    echo "mojo: applied $(basename "$patch")"
done
cat > $L/fw/mojo/NOTICE <<'NOTICE'
Palm's Mojo framework, copied from /usr/palm/frameworks/mojo on the reference TouchPad
(webOS CE 3.1.0): mojo.js, submission 506's assets, and the builtins webOS's own browser
provided (Prototype 1.6, palmInitFramework506 and palmInitFramework2205 - the Mojo 1 and
Mojo 2 frameworks - and the libraries MojoLoader hands out). builtins/palmcontactsVersion1_0.js
is webOS CE's copy, with its AppPrefs fix.
Copyright Palm, Inc. / Hewlett-Packard. Never released under an open licence; distributed by
Lunacy as abandonware: no owner has asserted rights since webOS was discontinued.
NOTICE

# The rest of /usr/palm/frameworks, at their own paths. Mojo 2 apps - Palm's own Video
# Player is one - load mojo2/mojo.js, which pulls in mojoloader.js and asks MojoLoader for
# mojo.core; Prototype comes from its own framework there rather than from a builtin. Only
# the frameworks something has needed are copied.
mkdir -p $L/fw/frameworks
for f in mojo2 prototype mojo.core underscore foundations globalization mojoloader.js \
         metascene.base metascene.videos metascene.videos.share \
         mediastream mediaextension mediacapture imagethumbnail mojodbshim media contacts \
         foundations.crypto foundations.io caja calendar \
         photos metascene.photos.base metascene.photos.thumbs metascene.photos.full \
         metascene.photos.crop metascene.slideshow; do
    cp -r $V/touchpad/$f $L/fw/frameworks/ 2>/dev/null || cp -r $V/touchpad/services-fw/$f $L/fw/frameworks/
done
chmod -R u+w $L/fw/frameworks
# webOS CE's contacts framework: the TouchPad's, with CE's AppPrefs fix (one prefs record, and
# duplicates healed), from the CE project's system/ (Workbench/vendor/webos-ce).
cp -r $V/webos-ce/system/usr/palm/frameworks/contacts/. $L/fw/frameworks/contacts/
# webOS CE's calendar framework (its repeat and southern daylight time fixes), then Lunacy's
# changes to it as diffs against CE's: LunaRuntimes/calendar/CHANGES.md says what each one is.
calendar_framework() {
    cp -r $V/webos-ce/system/usr/palm/frameworks/calendar/. "$1/"
    for patch in ../LunaRuntimes/calendar/patches/*.patch; do
        [ -e "$patch" ] || continue
        (cd "$1" && $PATCH -p1 --forward --silent --fuzz=0 --no-backup-if-mismatch < "$HERE/$patch") ||
            { echo "fetch-assets: $patch does not apply to CE's calendar framework" >&2; exit 1; }
        applied "$patch" "$1"
    done
}
calendar_framework $L/fw/frameworks/calendar
# mojo2's images and templates link to ../../../../mojocommon, which on the device is
# /usr/palm/frameworks/mojocommon, beside it; here mojocommon is served from fw/mojocommon, so
# a stand-in link lets those links resolve (and goes with the rest, below).
ln -s ../mojocommon $L/fw/frameworks/mojocommon
links $L/fw $L/fw.links
cat > $L/fw/frameworks/NOTICE <<'NOTICE'
Palm's frameworks, copied from /usr/palm/frameworks on the reference TouchPad
(webOS CE 3.1.0): mojo2 (submission 205), prototype, mojo.core, foundations, globalization,
mojoloader.js, the metascene frameworks the Video Player's scenes come from, the media
frameworks they and other apps ask MojoLoader for, and contacts (submission 114), which Email
imports for its address fields (webOS CE's copy, with its AppPrefs fix), with the foundations.crypto and foundations.io it loads,
caja, Google Caja's HTML sanitizer (Apache 2.0), which Email's compose window loads, and
calendar (submission 42), the events, repeats and time zones library Calendar loads (webOS CE's copy, with Lunacy's patches in LunaRuntimes/calendar), and
photos with the metascene.photos and metascene.slideshow frameworks, which Mojo's file picker
(com.palm.mojo-systemui) loads for its photo lists, from HP webOS 3.0.5 (the 3.0.5 copies of
the frameworks the TouchPad was copied for are byte-identical to its). `media` is /usr/lib/luna/luna-media-shim,
which the frameworks folder symlinks to.
Copyright Palm, Inc. / Hewlett-Packard, except underscore, which is MIT (Jeremy Ashkenas),
and prototype, which is MIT (Sam Stephenson). Palm's own is never released under an open
licence; distributed by Lunacy as abandonware, like Mojo itself.
NOTICE

# Enyo samples as installable apps: test apps, in the APK only with -PtestApps.
# The SDK samples load Enyo by an SDK-tree relative path; packaging them as apps points them
# at the framework path installed apps use (what palm-package'd samples needed on a device too).
for s in Sampler HelloWorld; do
    [ -z "$DESKTOP" ] || break
    id=com.palmdts.enyo.$(echo $s | tr A-Z a-z)
    cp -r $V/enyo-1.0/support/examples/$s $T/apps/$id
    sed -i 's#"../../../../1.0/framework/enyo.js"#"/usr/palm/frameworks/enyo/1.0/framework/enyo.js"#' $T/apps/$id/index.html
    sed -i "s#\"id\": *\"[^\"]*\"#\"id\": \"$id\"#" $T/apps/$id/appinfo.json
done

# JS services. Node is nodejs-mobile 0.3.3 (Node 12.19): the last release whose libnode.so loads
# on Android 5 (later ones need API 24). tools/node-launcher.cpp makes it an executable. Both
# ARM ABIs are built: 32-bit for the Android 5 test devices (webOS's own CPU class), 64-bit for
# the SoCs that can no longer run 32-bit code at all (Pixel 7 and later, and most phones
# since). Android installs the one the device runs.
#
# 16 KB memory pages: a device with them loads only libraries whose segments are 16 KB
# aligned, and Android 17 names any that aren't in a dialog on every launch of a debuggable
# build. nodejs-mobile's prebuilt libnode.so is 4 KB aligned, so for 64-bit tools/build-node.sh
# rebuilds it from the same source with the alignment, into v0.3.3-16k/; that copy is used
# when it exists, and the prebuilt otherwise, with a warning. 32-bit stays on the prebuilt
# (codepoet, 2026-10-01): it is the one proven on the Android 5 devices, and no 32-bit device
# has 16 KB pages. libc++_shared.so and the launcher come from NDK r28, which aligns 64-bit
# libraries to 16 KB by itself. Palm's service frameworks are the reference TouchPad's
# (Workbench/vendor/touchpad/services-fw), with their version symlinks resolved.
if [ -z "$DESKTOP" ]; then   # Node for Android: not Luna DE's (down to the "fi" before the ROM)
NDK=${ANDROID_NDK:-$HOME/Android/Sdk/ndk/android-ndk-r28c}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
[ -x $TC/bin/clang++ ] || { echo "fetch-assets: no NDK at $NDK (set ANDROID_NDK; BUILDING.md)" >&2; exit 1; }
rm -rf local-jni
for ABI in armeabi-v7a arm64-v8a; do
    case $ABI in
        armeabi-v7a) CXX=armv7a-linux-androideabi21-clang++; SYS=arm-linux-androideabi ;;
        arm64-v8a)   CXX=aarch64-linux-android21-clang++;    SYS=aarch64-linux-android ;;
    esac
    NM=$V/nodejs-mobile/v0.3.3/bin/$ABI
    if [ $ABI = arm64-v8a ]; then
        NM16=$V/nodejs-mobile/v0.3.3-16k/bin/$ABI
        if [ -f $NM16/libnode.so ]; then NM=$NM16; else echo "fetch-assets: $ABI: no 16 KB libnode.so (tools/build-node.sh); using nodejs-mobile's 4 KB prebuilt" >&2; fi
    fi
    J=local-jni/$ABI
    mkdir -p $J
    # Both stripped: nodejs-mobile ships libnode.so with its symbol tables and DWARF (10 MB of
    # the 44), and the NDK's libc++_shared.so is its unstripped copy.
    cp $NM/libnode.so $TC/sysroot/usr/lib/$SYS/libc++_shared.so $J/
    $TC/bin/llvm-strip --strip-all $J/libnode.so $J/libc++_shared.so
    # max-page-size aligns the launcher's LOAD segments and common-page-size ends its RELRO
    # region on a 16 KB boundary; NDK r28 does both by default for 64-bit, and the options
    # keep the 32-bit build the same.
    $TC/bin/$CXX -pie -fPIE -O2 -s -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 -o $J/liblunacynode.so tools/node-launcher.cpp -L$NM -lnode -llog
    echo "node: $ABI from $NM"
done
fi
# The webOS root filesystem's ROM (WebosRoot.kt): what the TouchPad's rootfs held for JS
# services and package scripts, laid into Lunacy's files/webos. Palm's service frameworks and
# jsservicelauncher, the system's own JS services and the db8 kinds they own, from the
# reference TouchPad (Workbench/vendor/touchpad/services-fw, os-services and etc-db).
R=$L/rootfs
mkdir -p $R/usr/palm/frameworks $R/usr/palm/services $R/usr/palm/public/accounts $R/etc/palm/db/kinds $R/etc/palm/db/permissions $R/etc/palm/tempdb $R/etc/palm/activities
for f in foundations foundations.crypto foundations.io foundations.json foundations.xml mojoservice mojoservice.transport mojoservice.transport.sync underscore globalization mojoloader.js calendar calendar.io contacts; do
    cp -r $V/touchpad/services-fw/$f $R/usr/palm/frameworks/ 2>/dev/null || cp -r $V/touchpad/$f $R/usr/palm/frameworks/
done
cp -r $V/touchpad/services-fw/jsservicelauncher $R/usr/palm/services/
cp -r $V/webos-ce/system/usr/palm/frameworks/contacts/. $R/usr/palm/frameworks/contacts/
chmod -R u+w $R/usr/palm/frameworks/calendar
calendar_framework $R/usr/palm/frameworks/calendar
cat > $R/usr/palm/frameworks/NOTICE <<'NOTICE'
Palm's JS service frameworks (foundations*, mojoservice*, globalization, underscore,
mojoloader.js, calendar - webOS CE's copy, with Lunacy's patches in LunaRuntimes/calendar, calendar.io, contacts - webOS CE's copy, with its AppPrefs fix) and jsservicelauncher, copied from /usr/palm on the reference TouchPad
(webOS CE 3.1.0). Status: treated as abandonware, like Mojo: no owner has asserted rights
since webOS was discontinued. underscore is MIT (Jeremy Ashkenas).
NOTICE
# The accounts service: LG's Apache 2.0 release, as the TouchPad runs it (its LICENSE comes along).
cp -r $V/touchpad/os-services/com.palm.service.accounts $R/usr/palm/services/
# The palmprofile service (com.palm.accountservices), as HP shipped it. The reference TouchPad
# runs it patched by the webOS Community Account Manager, whose postinst kept HP's originals as
# <file>.stock; those go back in place and the package's own additions come out, so that the
# package patches Lunacy's copy exactly as it patches a device's.
P=$R/usr/palm/services/com.palm.service.palmprofile
if [ -n "$DESKTOP" ]; then
    # Luna DE ships webOS CE's version of the service (codepoet, 2026-11-16): the one a current
    # CE image carries, already changed for the webOS Archive account, which is what a builder's
    # own TouchPad gives. The development machine keeps a copy of it beside its older one
    # (Workbench/vendor/touchpad/ce-image), since that older one is what Android's is made from.
    PP=$V/touchpad/ce-image/com.palm.service.palmprofile
    [ -d $PP ] || PP=$V/touchpad/os-services/com.palm.service.palmprofile
    [ -z "$(find $PP -name '*.stock')" ] ||
        { echo "fetch-assets: $PP is an older image's (it has .stock files), not webOS CE's own: get-assets-from-touchpad.sh --force takes a current one" >&2; exit 1; }
    cp -r $PP $P
    cat > $P/NOTICE <<'NOTICE'
The palmprofile service (bus name com.palm.accountservices) as webOS CE 3.1.0 ships it: HP's,
with the webOS CE project's changes for the webOS Archive account
(https://github.com/webOSArchive/webOS-Community-Edition), copied from
/usr/palm/services/com.palm.service.palmprofile on a TouchPad running it. HP's part: copyright
Palm, Inc. / Hewlett-Packard, never released under an open licence, distributed by Lunacy as
abandonware, like Mojo.
NOTICE
else
cp -r $V/touchpad/os-services/com.palm.service.palmprofile $P
find $P -name '*.stock' | while read f; do mv "$f" "${f%.stock}"; done
rm -f $P/handlers/UpdateUsernameCommandAssistant.js $P/handlers/SyncDeviceNameCommandAssistant.js $P/handlers/SignOutCommandAssistant.js
cat > $P/NOTICE <<'NOTICE'
HP's palmprofile service (bus name com.palm.accountservices), copied from
/usr/palm/services/com.palm.service.palmprofile on the reference TouchPad (webOS CE 3.1.0),
with the files the webOS Community Account Manager patches restored from the stock copies it
keeps. Copyright Palm, Inc. / Hewlett-Packard. Never released under an open licence;
distributed by Lunacy as abandonware, like Mojo.
NOTICE
fi
# Calendar's reminders service, which schedules each event's reminder as an activity and
# shows it through the app (Docs/architecture.md, "Calendar").
cp -r $V/touchpad/os-services/com.palm.service.calendar.reminders $R/usr/palm/services/
rm -f $R/usr/palm/services/com.palm.service.calendar.reminders/all-tests.json
cat > $R/usr/palm/services/com.palm.service.calendar.reminders/NOTICE <<'NOTICE'
Palm's calendar reminders service, copied from /usr/palm/services on the reference TouchPad
(webOS CE 3.1.0), without its test list. Copyright Palm, Inc. / Hewlett-Packard. Never
released under an open licence; distributed by Lunacy as abandonware, like Mojo.
NOTICE
# Calendar's meeting update service, which mails an event's attendees its invitation (an
# iCalendar part, made with calendar.io) through the account's own transport. mojomail-eas
# calls it for every event it sends up, with or without attendees, and fails the sync's
# notifications without it.
cp -r $V/touchpad/os-services/com.palm.service.calendar.meetingupdate $R/usr/palm/services/
cat > $R/usr/palm/services/com.palm.service.calendar.meetingupdate/NOTICE <<'NOTICE'
Palm's calendar meeting update service, copied from /usr/palm/services on the reference
TouchPad (webOS CE 3.1.0). Copyright Palm, Inc. / Hewlett-Packard. Never released under an
open licence; distributed by Lunacy as abandonware, like Mojo.
NOTICE
# Contacts' services (Docs/architecture.md, "Contacts"): the contacts service (vCards,
# favorites, sort order) and the linker, which joins contacts into the people the app lists.
# The linker is the community's 1.1.0.2, as webOS CE ships it. Their activities, the watches
# that start them, are the device's /etc/palm/activities files. The linker's plugins (for the
# phone, messaging and Just Type's smartkey, none of which Lunacy has) are left out; it starts
# without them, as it is written to.
for s in com.palm.service.contacts com.palm.service.contacts.linker; do
    cp -r $V/touchpad/os-services/$s $R/usr/palm/services/
    cp -r $V/touchpad/etc-activities/$s $R/etc/palm/activities/
done
# db8's own: its daily purge of deleted objects (Db8.kt, scheduledPurge), the device's file. Not
# its 5-minute space check (com.palm.db.space.json): Lunacy's db8 keeps no quotas to check.
mkdir -p $R/etc/palm/activities/com.palm.db
cp $V/touchpad/etc-activities/com.palm.db/com.palm.db.purge.json $R/etc/palm/activities/com.palm.db/
rm -f $R/usr/palm/services/com.palm.service.contacts/run_tests.sh $R/usr/palm/services/com.palm.service.contacts/testSpec.json
cat > $R/usr/palm/services/com.palm.service.contacts/NOTICE <<'NOTICE'
Palm's contacts service, copied from /usr/palm/services on the reference TouchPad
(webOS CE 3.1.0), without its test runner, and its activity file from /etc/palm/activities.
Copyright Palm, Inc. / Hewlett-Packard. Never released under an open licence; distributed by
Lunacy as abandonware, like Mojo.
NOTICE
cat > $R/usr/palm/services/com.palm.service.contacts.linker/NOTICE <<'NOTICE'
The contacts linker service, copied from /usr/palm/services on the reference TouchPad
(webOS CE 3.1.0), where it is the community's 1.1.0.2 (Herman van Hazendonk), as webOS CE
ships it; and its activity file from /etc/palm/activities. Copyright LG Electronics, Inc.;
Apache 2.0 (see LICENSE).
NOTICE
# The photos service, which makes Photos & Videos' thumbnails (Docs/architecture.md, "Photos
# and videos"). Its install script for developers stays out.
cp -r $V/touchpad/os-services/com.palm.service.photos $R/usr/palm/services/
rm -f $R/usr/palm/services/com.palm.service.photos/install-on-device.sh
# Lunacy's changes to it, as diffs against the TouchPad's (LunaRuntimes/photos-service/CHANGES.md).
for patch in ../LunaRuntimes/photos-service/patches/*.patch; do
    [ -e "$patch" ] || continue
    (cd $R/usr/palm/services/com.palm.service.photos && $PATCH -p1 --forward --silent --fuzz=0 --no-backup-if-mismatch < "$HERE/$patch") ||
        { echo "fetch-assets: $patch does not apply to the TouchPad's photos service" >&2; exit 1; }
    applied "$patch" "$R/usr/palm/services/com.palm.service.photos"
done
cat > $R/usr/palm/services/com.palm.service.photos/NOTICE <<'NOTICE'
Palm's photos service, copied from /usr/palm/services on the reference TouchPad (webOS CE
3.1.0), without its developer install script, with Lunacy's changes in
LunaRuntimes/photos-service (marked [Lunacy]). Copyright Palm, Inc. / Hewlett-Packard. Never
released under an open licence; distributed by Lunacy as abandonware, like Mojo.
NOTICE
# webOS CE's photo edit service, which writes what Photos & Videos 3.2.0's rotate and crop
# editor saves (Docs/architecture.md, "Photos and videos"); Workbench/vendor/webos-ce/COMMIT
# says from which commit.
cp -r $V/webos-ce/apps/org.webosarchive.photos.service $R/usr/palm/services/
cat > $R/usr/palm/services/org.webosarchive.photos.service/NOTICE <<'NOTICE'
webOS Archive's photo edit service for Photos & Videos 3.2.0, from the webOS CE project's tree
(https://github.com/webOSArchive/webOS-Community-Edition/tree/main/apps/org.webosarchive.photos.service),
unchanged.
NOTICE
# The system's own account template, which the accounts service reads: webOS CE's, named
# "webOS Account" (Workbench/vendor/webos-ce, the CE project's system/).
cp -r $V/webos-ce/system/usr/palm/public/accounts/com.palm.palmprofile $R/usr/palm/public/accounts/
cat > $R/usr/palm/public/accounts/NOTICE <<'NOTICE'
The palmprofile account template and its images, as the webOS CE project ships them (HP's
from /usr/palm/public/accounts, named "webOS Account"). Copyright Palm, Inc. /
Hewlett-Packard; abandonware.
NOTICE
# db8 kinds and permissions those services own, from /etc/palm on the reference TouchPad.
for k in com.palm.palmprofile com.palm.account.credentials com.palm.service.accounts \
         com.palm.service.calendar.reminders com.palm.service.calendar.remindersstatus; do
    cp -r $V/touchpad/etc-db/db/kinds/$k $R/etc/palm/db/kinds/
done
cp -r $V/touchpad/etc-db/db/permissions/com.palm.service.accounts $R/etc/palm/db/permissions/
# App Catalog's magazine kinds, owned on the device by com.palm.service.appcatalog: the catalog
# looks its edition up in them as it starts, and an unknown kind was an error where the device
# answers an empty list.
for k in com.palm.appcatalog com.palm.appcatalog.editionfile com.palm.appcatalog.editioninfo; do
    cp $V/touchpad/etc-db/db/kinds/$k $R/etc/palm/db/kinds/
    cp $V/touchpad/etc-db/db/permissions/$k $R/etc/palm/db/permissions/
done
# Contacts' kinds: person and contact (which Email looks senders up in, too), the profile
# account's contacts, the app's preferences, and the linker's own. Also the IM login states
# (owned by the messaging app, which Lunacy doesn't have): Contacts watches them, as it does
# the tempdb's buddy statuses, and a TouchPad always has both kinds, empty without an IM
# account. Without them the watch fails and Enyo retries it every 10 seconds.
for k in com.palm.person com.palm.contact com.palm.contact.palmprofile com.palm.app.contacts.prefs \
         com.palm.linker.rev com.palm.manualLink com.palm.manualUnlink \
         com.palm.person.favoritebackup com.palm.person.speeddialbackup com.palm.imloginstate; do
    cp -r $V/touchpad/etc-db/db/kinds/$k $R/etc/palm/db/kinds/
    cp -r $V/touchpad/etc-db/db/permissions/$k $R/etc/palm/db/permissions/
done
# The activity manager's own kind, where it keeps persistent activities across restarts.
cp $V/touchpad/etc-db/db/kinds/com.palm.activity $R/etc/palm/db/kinds/
cp $V/touchpad/etc-db/db/permissions/com.palm.activitymanager $R/etc/palm/db/permissions/
# The Web app's bookmark, history and preference kinds, owned on the device by the system
# rather than the app (Lunacy ships Palm's app; see its NOTICE).
for k in com.palm.browserbookmarks com.palm.browserhistory com.palm.browserpreferences; do
    cp $V/touchpad/etc-db/db/kinds/$k $R/etc/palm/db/kinds/
    cp $V/touchpad/etc-db/db/permissions/$k $R/etc/palm/db/permissions/
done
# /usr/palm/ipkgs/manifest.json lists the packages a device's ROM ships, which App Catalog offers
# to revert to (the reference TouchPad lists 14, the catalog among them). Lunacy's ROM ships no
# packages, so it lists none.
mkdir -p $R/usr/palm/ipkgs && echo '[]' > $R/usr/palm/ipkgs/manifest.json
cp -r $V/touchpad/etc-db/tempdb/kinds $V/touchpad/etc-db/tempdb/permissions $R/etc/palm/tempdb/
cat > $R/etc/palm/NOTICE <<'NOTICE'
db8 kind and permission files for the accounts, palmprofile and calendar reminders services,
contacts (people, contacts, the app's preferences and the linker's), the activity manager, App Catalog, the
Web app and the carrier settings, from /etc/palm on the reference TouchPad (webOS CE 3.1.0). Copyright Palm, Inc. /
LG Electronics.
NOTICE

# The TouchPad's native mail services and the file cache (Docs/architecture.md, "Native
# services"): Palm's own mojomail-imap, mojomail-smtp and filecache binaries and the libraries
# they link, run as they shipped under the PDK's glibc runtime. Lunacy's liblunaservice.so
# (the PDK runtime) stands in for the device's, which spoke to ls-hubd, so the device's isn't
# copied. Their bus names and command lines are the device's D-Bus service files. The mail
# services link OpenSSL 1.1 through webOS CE's ssl11mail shim (TLS 1.2), as the reference
# TouchPad runs them; the old curl, OpenSSL 0.9.8 and libWebOsProxy it reaches only through
# that shim's path are left out. From Workbench/vendor/touchpad/email.
E=$V/touchpad/email
mkdir -p $R/usr/bin $R/usr/lib $R/usr/share/dbus-1/system-services $R/etc/palm/db_kinds $R/etc/palm/filecache_types
if [ -z "$DESKTOP" ]; then   # the programs and their libraries: Android's only
cp $E/usr/bin/mojomail-imap $E/usr/bin/mojomail-smtp $E/usr/bin/filecache $R/usr/bin/
for l in libmojocore.so libmojoluna.so libmojodb.so libemail-common.so libpalmsocket.so libPmLogLib.so \
         libPmStateMachineEngine.so libglib-2.0.so.0 libgthread-2.0.so.0 libgio-2.0.so.0 libgobject-2.0.so.0 \
         libgmodule-2.0.so.0 libglibmm-2.4.so.1 libgiomm-2.4.so.1 libsigc-2.0.so.0 libboost_regex.so.1.39.0 \
         libboost_system.so.1.39.0 libboost_filesystem.so.1.39.0 libicuuc.so.36 libicui18n.so.36 libicutu.so.36 \
         libicudata.so.36 libjemalloc.so libjemalloc_mt.so libcares.so.2 libcjson.so libmjson.so libgoodfork.so.0; do
    cp $E/sysroot/usr/lib/$l $R/usr/lib/
done
# ssl11mail's links name /usr/lib/ssl11 by its absolute path on the device; here they are
# relative, because the glibc loader reads LD_LIBRARY_PATH in Android's own filesystem.
cp -r $E/usr/lib/ssl11 $R/usr/lib/
mkdir -p $R/usr/lib/ssl11mail
cp $E/usr/lib/ssl11mail/libssl_compat.so $E/usr/lib/ssl11mail/libcurl.so.4.5.0 $E/usr/lib/ssl11mail/mailssl.cnf $R/usr/lib/ssl11mail/
for l in libcrypto.so.0.9.8 libcrypto.so.1.1; do ln -sfn ../ssl11/libcrypto.so.1.1 $R/usr/lib/ssl11mail/$l; done
for l in libssl.so.0.9.8 libssl.so.1.1; do ln -sfn ../ssl11/libssl.so.1.1 $R/usr/lib/ssl11mail/$l; done
ln -sfn libcurl.so.4.5.0 $R/usr/lib/ssl11mail/libcurl.so.4
fi
for s in com.palm.imap com.palm.smtp com.palm.filecache; do
    cp $E/usr/share/dbus-1/system-services/$s.service $R/usr/share/dbus-1/system-services/
done
# Their db8 kinds (db_kinds is the configurator's other kind folder on the device), the file
# cache's configuration and types, and the IMAP account template.
cp $E/etc/palm/db_kinds/com.palm.imap.* $R/etc/palm/db_kinds/
# The carrier settings kind, owned on the device by the carrier database (which a wifi
# TouchPad has, with nothing in it). Messaging watches it from the moment it starts, at boot;
# a TouchPad answers an empty list, and without the kind the watch failed and Enyo retried it
# every 10 seconds for ever.
cp $V/touchpad/etc-db/db_kinds/com.palm.carrierdb.settings.current $R/etc/palm/db_kinds/
cp $V/touchpad/etc-db/db/permissions/com.palm.carrierdb $R/etc/palm/db/permissions/
cp $E/etc/palm/FileCache.conf $R/etc/palm/
cp $E/etc/palm/filecache_types/* $R/etc/palm/filecache_types/
cp -r $E/usr/palm/public/accounts/com.palm.imap $R/usr/palm/public/accounts/
# The "Email Account" template Email offers for any IMAP account, and the list of which app
# handles which resource, which Email reads.
cp -r $E/usr/palm/public/accounts/com.palm.othermail $R/usr/palm/public/accounts/
cp $V/touchpad/command-resource-handlers.json $R/usr/palm/
# Exchange ActiveSync: Palm's mojomail-eas (mail, contacts, calendar and tasks over EAS), as the
# reference TouchPad runs it, on the same libraries and ssl11mail shim, with libxml2 besides
# (autodiscover). Its kinds and the security-policy permission are /etc/palm/db's; the base
# kinds it extends that no bundled app brings (security policies, the system manager's, and
# tasks and task lists, which the TouchPad keeps in /etc/palm whether or not Tasks is there)
# come with it. From Workbench/vendor/touchpad/eas, and etc-db for the tasks.
A=$V/touchpad/eas
[ -n "$DESKTOP" ] || cp $A/usr/bin/mojomail-eas $R/usr/bin/
[ -n "$DESKTOP" ] || cp $A/sysroot/usr/lib/libxml2.so.2 $R/usr/lib/
cp $A/usr/share/dbus-1/system-services/com.palm.eas.service $R/usr/share/dbus-1/system-services/
# webOS CE 3.2.0's mail services also preload its mail shim (libce-mailshim.so: CE's OAuth for
# mail), which Lunacy doesn't ship: it signs mail in its own way (Docs/oauth.md). Taken out, so
# a 3.2.0 TouchPad's files start the services as 3.1.0's do.
for s in com.palm.imap com.palm.smtp com.palm.eas; do
    sed -i.bak 's|:/usr/lib/ssl11mail/libce-mailshim\.so||' $R/usr/share/dbus-1/system-services/$s.service
    rm -f $R/usr/share/dbus-1/system-services/$s.service.bak
done
cp $A/etc/palm/db/kinds/* $R/etc/palm/db/kinds/
cp $A/etc/palm/db/permissions/com.palm.securitypolicy.eas $R/etc/palm/db/permissions/
cp $A/etc/palm/db_kinds/com.palm.securitypolicy $A/etc/palm/db_kinds/com.palm.securitypolicy.device $R/etc/palm/db_kinds/
cp $V/touchpad/etc-db/db/permissions/com.palm.securitypolicy $R/etc/palm/db/permissions/
for k in com.palm.task com.palm.tasklist com.palm.tasklist.alltasks com.palm.tasklist.unfiled; do
    cp $V/touchpad/etc-db/db/kinds/$k $R/etc/palm/db/kinds/
    cp $V/touchpad/etc-db/db/permissions/$k $R/etc/palm/db/permissions/
done
cp -r $A/usr/palm/public/accounts/com.palm.eas $R/usr/palm/public/accounts/
# The system service's zone list, which getTimeZoneFromEasData picks a zone from for every
# Exchange calendar event (SystemService.kt). From Workbench/vendor/touchpad/tz.
cp $V/touchpad/tz/ext-timezones.json $R/usr/palm/
cat > $R/usr/palm/NOTICE.timezones <<'NOTICE'
ext-timezones.json: the system service's list of time zones, from /usr/palm on the reference
TouchPad (webOS CE 3.1.0). Copyright Palm, Inc. / Hewlett-Packard; distributed by Lunacy as it
shipped, as abandonware.
NOTICE
cat > $R/usr/bin/NOTICE.mail <<'NOTICE'
mojomail-imap, mojomail-smtp, mojomail-eas and filecache, the D-Bus service files that start
them, and the libraries under /usr/lib they link (libmojo*, libemail-common, libpalmsocket,
libPmLogLib, libPmStateMachineEngine), with the IMAP, Exchange (eas) and "Email Account"
(othermail) templates, the EAS, security-policy and task kinds under /etc/palm/db,
/usr/palm/command-resource-handlers.json and the kinds under
/etc/palm/db_kinds, copied from the reference TouchPad (webOS CE 3.1.0). Copyright Palm, Inc. /
Hewlett-Packard; LG Electronics later released mojomail, db8 and filecache's predecessors
under the Apache 2.0 licence (https://github.com/openwebos). Distributed by Lunacy as they
shipped, as abandonware.
Third-party libraries from the same device, each under its own licence: GLib, GIO, GObject,
GModule, GThread, glibmm, giomm and libsigc++ (LGPL 2.1), Boost 1.39 (Boost Software
Licence), ICU 3.6 (ICU licence), jemalloc (BSD), c-ares (MIT), cJSON / mjson (MIT), libxml2
2.7.2 (MIT).
/usr/lib/ssl11 and /usr/lib/ssl11mail: OpenSSL 1.1 (OpenSSL / SSLeay licence), curl 4.5.0
(curl licence) and the webOS CE community's libssl_compat shim and mailssl.cnf, from the
reference TouchPad, where webOS CE runs the mail services on them for TLS 1.2.
NOTICE

# Hybrid apps' plugins (Docs/pdk.md, "Hybrid apps"). Quick Office's links the rest of the
# TouchPad's ICU 3.6 (its io, layout and paragraph-layout libraries), beside the four the mail
# services brought. From Workbench/vendor/touchpad/icu.
[ -n "$DESKTOP" ] || cp $V/touchpad/icu/usr/lib/libicuio.so.36 $V/touchpad/icu/usr/lib/libicule.so.36 $V/touchpad/icu/usr/lib/libiculx.so.36 $R/usr/lib/
[ -n "$DESKTOP" ] || cat > $R/usr/lib/NOTICE.icu <<'NOTICE'
libicuio.so.36, libicule.so.36 and libiculx.so.36: ICU 3.6 (ICU licence,
https://github.com/unicode-org/icu/blob/main/LICENSE), as the reference TouchPad (webOS CE
3.1.0) ships them in /usr/lib.
NOTICE
# Messaging's instant messaging (Docs/messaging.md): webOS CE's stack, as the reference TouchPad
# runs it. Herrie's IM transport (imlibpurpleservice) with CE's libpurple 2.14.13, its newer
# runtime (/usr/lib/synergy-runtime: GLib 2.x and GIO, libffi, tidy, opus, ogg, nsl, zlib) and
# helper plugins, CE's chat threader, kinds and activities; AIM's protocol plugin, libaim.so,
# built from Pidgin 2.14.2 with webOS Chat's defaults (the webOS Chat project's
# client/libaim/build-touchpad.sh: CE has none, Pidgin dropped AIM in 2.14.3). The services
# start with the runtime folder first on their library path; Lunacy's glibc and libstdc++
# serve in place of CE's. Messaging itself is in CoreApps. From Workbench/vendor/touchpad/messaging
# (CE). webOS Chat's own account type replaced Palm's AIM one, so a password is never asked for.
M=$V/touchpad/messaging
mkdir -p $R/usr/lib/purple-2 $R/usr/lib/synergy-runtime $R/etc/palm/tempdb/kinds $R/etc/palm/tempdb/permissions $R/etc/palm/contact_linker_plugins
# The transport itself is rebuilt from codepoet's imlibpurpleservice fork (the auto-away, buddy
# removal crash and presence fixes, on their way to Herrie's repository as a pull request) by
# webos-doctor-ce's transport build; Workbench/vendor/im/transport/SOURCE says from what.
if [ -z "$DESKTOP" ]; then
cp $V/im/transport/imlibpurpletransport $R/usr/bin/
cp $M/libpurple.so.0.14.13 $R/usr/lib/libpurple.so.0
cp $M/usr/lib/synergy-runtime/* $R/usr/lib/synergy-runtime/
for p in libaim.so idle.so newline.so offlinemsg.so autoaccept.so statenotify.so; do cp $M/usr/lib/purple-2/$p $R/usr/lib/purple-2/; done
fi
cat > $R/usr/share/dbus-1/system-services/com.palm.imlibpurple.service <<'SVC'
[D-BUS Service]
Name=com.palm.imlibpurple
Exec=/usr/bin/env LD_LIBRARY_PATH=/usr/lib/synergy-runtime /usr/bin/imlibpurpletransport -c {\"log\":{\"appender\":{\"type\":\"pmlog\"},\"levels\":{\"imlibpurple\":\"info\"}}} PalmPre Palm-Pre/1.5
SVC
cp $M/usr/share/dbus-1/system-services/com.palm.messaging.chatthreader.service $R/usr/share/dbus-1/system-services/
cp $M/etc/palm/db/kinds/* $R/etc/palm/db/kinds/
cp $M/etc/palm/db/permissions/* $R/etc/palm/db/permissions/
cp $M/etc/palm/tempdb/kinds/* $R/etc/palm/tempdb/kinds/
cp $M/etc/palm/tempdb/permissions/com.palm.imbuddystatus $R/etc/palm/tempdb/permissions/
cp -r $M/etc/palm/activities/* $R/etc/palm/activities/
cp $M/etc/palm/contact_linker_plugins/* $R/etc/palm/contact_linker_plugins/
cp -r $M/usr/palm/services/com.palm.messaging.chatthreader $R/usr/palm/services/
# A device webOS Chat's enabler has run on keeps its backups beside the file it changed; not the ROM's.
rm -f $R/usr/palm/services/com.palm.messaging.chatthreader/assistants/*.webos-chat-*
cp -r $M/usr/palm/frameworks/messaging.library $M/usr/palm/frameworks/contacts.plugin.messaging $R/usr/palm/frameworks/
# The Android account type, Lunacy's own: its page is the core app beside it.
cp -r ../CoreApps/org.webosarchive.lunacy.androidaccount/account $R/usr/palm/public/accounts/org.webosarchive.lunacy.androidaccount
# Google and Microsoft mail, signed in with OAuth (Docs/oauth.md): their page is the core app
# org.webosarchive.lunacy.signin, and Palm's IMAP service is their mail, or for Microsoft's work
# and school accounts its Exchange ActiveSync service (Docs/outlook-eas.md); Microsoft's IMAP
# type is hidden, reached as the fallback for personal accounts. Each brings its icons.
for t in ../CoreApps/org.webosarchive.lunacy.signin/accounts/*; do
  rm -rf $R/usr/palm/public/accounts/${t##*/}; cp -r $t $R/usr/palm/public/accounts/
done
# webOS Chat's account type and service: with a webOS Account signed in, the service fetches
# the chat credentials and makes the AIM account, so nobody types a pass phrase (messaging.md).
# They come from the webOS Chat project's repository at the commit pinned here (its
# client/webos-chat), cloned into Workbench/vendor/oscar when it isn't there; a local clone's
# working tree is left as it is. Move the pin to take a newer version.
OSCAR_REPO=https://github.com/webOSArchive/Oscar-AIM-for-webOS.git
OSCAR_COMMIT=d73da476b0b65a5e33477f245c46cf883d8d4585
O=$V/oscar
[ -d $O/.git ] || git clone -q $OSCAR_REPO $O
git -C $O cat-file -e "$OSCAR_COMMIT^{commit}" 2>/dev/null || git -C $O fetch -q origin ||
    { echo "fetch-assets: can't fetch webOS Chat from $OSCAR_REPO" >&2; exit 1; }
WC=$(mktemp -d)
trap 'rm -rf "$WC"' EXIT
git -C $O archive $OSCAR_COMMIT client/webos-chat | tar -x -C $WC ||
    { echo "fetch-assets: webOS Chat commit $OSCAR_COMMIT isn't in $O" >&2; exit 1; }
rm -rf $R/usr/palm/services/com.palm.webosarchive.chat
cp -r $WC/client/webos-chat/service $R/usr/palm/services/com.palm.webosarchive.chat
cp -r $WC/client/webos-chat/accounts/org.webosarchive.chat $R/usr/palm/public/accounts/
# Its page in Accounts (the account type's validator.customUI): Add Account turns chat on,
# removing the account turns it off. A hidden app, bundled like the core apps.
rm -rf $L/apps/org.webosarchive.chat.setup
cp -r $WC/client/webos-chat/app/org.webosarchive.chat.setup $L/apps/
rm -rf $WC
cat > $R/usr/bin/NOTICE.messaging <<'NOTICE'
imlibpurpletransport: webOS CE's IM transport (imlibpurpleservice, Herrie and the webOS CE
community, https://github.com/webOS-ports/imlibpurpleservice), Apache 2.0, built from codepoet's
fork (https://github.com/codepoet80/imlibpurpleservice) for webOS CE's runtime; from the reference
TouchPad (webOS CE 3.1.0): the chat threader (Palm's, with the webOS CE project's fixes),
the messaging kinds, activities and frameworks.
/usr/lib/libpurple.so.0 (libpurple 2.14.13) and its helper plugins in /usr/lib/purple-2: Pidgin's
libpurple (GPL 2 or later, https://pidgin.im), as webOS CE built them.
/usr/lib/purple-2/libaim.so: Pidgin 2.14.2's OSCAR (AIM) plugin (GPL 2 or later), built for
webOS CE's libpurple by the webOS Chat project with four defaults changed (login host
oscar.webosarchive.org, MD5 login, no TLS); its build script and the change are in that project,
the source is Pidgin 2.14.2's release (https://pidgin.im).
/usr/palm/services/com.palm.webosarchive.chat, the account type org.webosarchive.chat and its
setup app org.webosarchive.chat.setup: the webOS Chat project's (codepoet, https://github.com/webOSArchive/Oscar-AIM-for-webOS), at the
commit fetch-assets.sh pins.
/usr/lib/synergy-runtime: webOS CE's runtime for the transport, from the same device: GLib, GIO,
GObject, GModule and GThread (LGPL 2.1), libffi (MIT), tidy-html5 (W3C licence), Opus (BSD),
libogg (BSD), libnsl (LGPL 2.1), zlib (zlib licence).
NOTICE
# /etc/mtab, the mounts as the TouchPad's /proc/mounts listed them (measured, less each app's
# jail): Adobe Reader's plugin opens a document only while /media/internal is mounted, which
# was how a device in USB drive mode turned it away. Native code reads it through the preload.
mkdir -p $R/etc
cat > $R/etc/mtab <<'MTAB'
rootfs / rootfs rw 0 0
/dev/root /boot ext3 ro,relatime,errors=continue,barrier=0,data=writeback 0 0
/dev/mapper/store-root / ext3 ro,relatime,errors=continue,barrier=0,data=writeback 0 0
proc /proc proc rw,relatime 0 0
sysfs /sys sysfs rw,relatime 0 0
tmpfs /dev tmpfs rw,relatime,size=2048k,mode=755 0 0
devpts /dev/pts devpts rw,relatime,gid=5,mode=620 0 0
/dev/mapper/store-var /var ext3 rw,noatime,errors=continue,barrier=0,data=writeback 0 0
tmpfs /tmp tmpfs rw,relatime,size=40960k 0 0
tmpfs /var/run tmpfs rw,relatime,size=16384k 0 0
tmpfs /var/tmp tmpfs rw,relatime,size=32768k 0 0
tmpfs /media/ram tmpfs rw,relatime 0 0
/dev/mapper/store-log /var/log ext3 rw,noatime,errors=continue,barrier=0,data=writeback 0 0
cryptofs /media/cryptofs fuse.cryptofs rw,nosuid,nodev,relatime,user_id=0,group_id=0,allow_other 0 0
/dev/mapper/store-cryptodb /var/db ext3 rw,noatime,errors=continue,barrier=0,data=ordered 0 0
/dev/mapper/store-cryptofilecache /var/file-cache ext3 rw,noatime,errors=continue,user_xattr,barrier=0,data=writeback 0 0
extractfs /var/luna/data/extractfs fuse.extractfs rw,nosuid,nodev,relatime,user_id=0,group_id=0 0 0
/dev/mapper/store-media /media/internal vfat rw,relatime,fmask=0000,dmask=0000,allow_utime=0022,codepage=cp437,iocharset=iso8859-1,shortname=mixed,utf8,errors=remount-ro 0 0
MTAB

# OpenAL's configuration, as the TouchPad had it: its OpenAL Soft 1.11 (the PDK runtime's
# libopenal.so.1) plays through SDL with these settings. PDK apps read /etc/openal through
# the preload (LunaRuntimes/pdk/libpreload), which looks it up here.
if [ -z "$DESKTOP" ]; then   # OpenAL's settings, busybox: the PDK's and package scripts', Android's only
mkdir -p $R/etc/openal
cp $V/touchpad/etc-openal/alsoft.conf $R/etc/openal/
cat > $R/etc/openal/NOTICE <<'NOTICE'
alsoft.conf from /etc/openal on the reference TouchPad (webOS CE 3.1.0): OpenAL Soft's sample
configuration (LGPL 2, https://github.com/kcat/openal-soft) with Palm's settings.
NOTICE

# busybox: webOS's /bin and /usr/bin were busybox, and package scripts are written for it.
# Packaged as a library so that Android installs it where it may be run, one per ABI. It is
# built from source against bionic by tools/build-busybox.sh, which says why: the prebuilt
# static busyboxes are killed by Android 10 and later's seccomp policy (exit 159). The build
# lives in local-build/, which this script doesn't empty, and is made here the first time.
BBO=local-build/busybox/out
[ -f $BBO/BUILT ] || NDK=$NDK sh tools/build-busybox.sh ||
    { echo "fetch-assets: tools/build-busybox.sh failed" >&2; exit 1; }
for ABI in armeabi-v7a arm64-v8a; do cp $BBO/$ABI/libbusybox.so local-jni/$ABI/; done
echo "fetch-assets: busybox: $(cat $BBO/BUILT)"
cat > $L/rootfs/NOTICE.busybox <<'NOTICE'
busybox 1.37.0 (libbusybox.so in the APK), GPL-2.0, built from the unmodified source
https://busybox.net/downloads/busybox-1.37.0.tar.bz2 by AndroidLuna/tools/build-busybox.sh
(https://github.com/webOSArchive/Lunacy/blob/main/AndroidLuna/tools/build-busybox.sh), which
holds the configuration: defconfig with FEATURE_SUID, STATIC and the applets Android's libc
can't build turned off, compiled against bionic with -DBB_GLOBAL_CONST= .
NOTICE
fi
# The ROM's symlinks, made on the device as links (WebosRoot.syncRom), and its file list, so
# that Lunacy needn't walk it with AssetManager.list(), which reads the APK's whole asset
# index on every call.
chmod -R u+w $R
# The APK leaves out what aapt's default ignore pattern names (dotfiles, *~, *.scc, thumbs.db,
# picasa.ini, CVS); a file listed but not packaged would stop the ROM's sync. Git's own files
# came with CE's chat threader.
find $R -type f \( -name '.*' -o -name '*~' -o -name '*.scc' -o -iname thumbs.db -o -iname picasa.ini \) -delete
links $R $L/rootfs.links
(cd $L/rootfs && find . -type f | sed 's#^\./##' | sort) > $L/rootfs.index
# The PDK runtime goes into local-assets and local-jni, both emptied above, so it is built
# again on every run (its downloads and builds are kept in local-build/pdk).
if [ -n "$DESKTOP" ]; then
    # The folders the native programs would have had are empty here, and go.
    rmdir $R/usr/lib/purple-2 $R/usr/lib/synergy-runtime $R/usr/lib 2>/dev/null || true
    echo "Made by fetch-assets.sh --desktop: Luna DE's part only, without the Android build's native programs." > $L/DESKTOP-ONLY
    echo "local-assets ready for Luna DE: $(du -sh $L | cut -f1)"
    sdk_pending
    exit 0
fi
NDK=$NDK sh tools/build-pdk.sh > /dev/null || { echo "fetch-assets: tools/build-pdk.sh failed" >&2; exit 1; }
echo "local-assets ready: $(du -sh $L | cut -f1); local-jni: $(du -sh local-jni | cut -f1)"
sdk_pending
