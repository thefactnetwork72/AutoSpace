# Third-party software notices

## eSpeak-NG

AutoSpace includes the eSpeak-NG native grapheme-to-phoneme library and its language data for offline Hindi phonemization.

- Project: https://github.com/espeak-ng/espeak-ng
- License: GNU General Public License, version 3 or (at your option) any later version (GPL-3.0-or-later).
- License text: `app/src/main/assets/third_party/espeak-ng-COPYING.txt`
- Source used by CI: eSpeak-NG upstream tag `1.52.0`.
- The AutoSpace integration JNI bridge is provided in `app/src/main/cpp/espeak_jni.cpp`.

The eSpeak-NG library is provided without warranty. Users receiving a distributed build must be given the corresponding source code and the GPL rights that apply to the combined work. This repository provides the corresponding source and build instructions. For a distributed binary, make the exact source corresponding to that binary available to recipients for the period required by GPLv3.

The Hindi Kitten TTS 2 Nano model and voice files are separate assets and retain their own Apache-2.0 licensing; see the model publisher's license and notices.
