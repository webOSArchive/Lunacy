# Lunacy's changes to webOS CE's accounts library

Lunacy's Enyo takes `framework/lib/accounts` from the webOS CE project (the community
enyo-accounts 1.1.1.1, `Workbench/vendor/webos-ce`), not from the TouchPad, and
`AndroidLuna/fetch-assets.sh` applies the patches here to it after copying it in. They are kept
apart from [the Enyo patches](../enyo-1.0/CHANGES.md) because the SDK
([webos-sdk-redux](https://github.com/webOSArchive/webos-sdk-redux)) builds its Enyo from the
TouchPad's tree, where CE's Add Account list doesn't exist. The library is the webOS CE
project's, so a change here is one to offer back to it.

The patches are in `patches/`, which fetch-assets.sh reads.

### 0002-password-reveal.patch

The sign-in password field has the Show/Hide control: `revealable: true` on the
`PasswordInput` in `source/credentials.js`, the same line Enyo patch 0018
([its entry](../enyo-1.0/CHANGES.md)) gives the TouchPad's copy of this library, which this one
replaces. From LuneOS ([webOS-ports/enyo-1.0@4efd9b9](https://github.com/webOS-ports/enyo-1.0/commit/4efd9b9332a7cd00319b23ddf5adbc427d07c417));
a rule 0 exception by codepoet's decision, 2026-12-04 ([luna-deltas.md](../../Docs/luna-deltas.md) B25).
A change to offer back to webOS CE with the framework's.

### 0001-template-subtitle.patch (retired 2026-11-26: in webOS CE 3.2.0)

webOS CE took this change into its own library for 3.2.0 (its `add-account.js`, for its
Microsoft 365 template), so Lunacy's copy of CE's 3.2.0 library has it and the patch is gone.
What it was:


An account template may give the line under its name in Add Account (`loc_subtitle`).

CE's Add Account list writes each type's capabilities under its name ("Email · Contacts ·
Calendar"). Lunacy's single Microsoft type has Exchange's capabilities, but a personal
Microsoft account falls back to IMAP and gets mail only ([outlook-eas.md](../../Docs/outlook-eas.md)),
so the capabilities promise too much. With `loc_subtitle` the template says it itself:
"Email (Calendar and Contacts, if available)" (codepoet, 2026-11-08). A template without it is
listed as before, and the search box searches whichever line is shown.
