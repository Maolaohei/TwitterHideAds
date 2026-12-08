Twitter Hide Ads is an independent Xposed module and is not affiliated with X Corp., Twitter, Vector, libxposed or DexKit.

## X Pro 4.0.0-xpro.1 derivative

This fork is used as the engine base of **X Pro 4.0.0-xpro.1** (`me.yg.xadslim`). The upstream project **Twitter Hide Ads** and its original implementation are by **MrxSiN** — <https://github.com/MrxSiN/TwitterHideAds> / <https://github.com/MrxSiN>. X Pro adds the settings UI, account/keyword filters, media-save integration and release packaging; upstream copyright remains with MrxSiN and the Twitter Hide Ads contributors. Both projects are distributed under GPL-3.0.

The module uses one adaptive upstream Video Tab dataset hook alongside the adaptive post render boundaries. Internal host-app structures may change without notice; all adaptive paths fail open when confidence or compatibility is insufficient.

The launcher icon (`docs/icon.svg`, `app/src/main/res/drawable/ic_launcher_foreground.xml`) is original vector artwork for this project; the X mark is a trademark of X Corp. and is used only to identify the app the module targets.
