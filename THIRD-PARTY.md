# Material from other projects

The MIT licence of this repository does not cover the files below. They are also inside `install/NokiaMessenger.jar`.

## Emoji pictures

`app/res/emoji16.png` and `app/res/emoji24.png` are made from [Twemoji](https://github.com/jdecked/twemoji),
copyright Twitter, Inc and other contributors, licensed under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

Changes: the pictures were made smaller and joined into two sheets by `app/tools/makeemoji.py`.

## T9 dictionaries

`app/res/pl.dic` and `app/res/en.dic` are made from the 2018 word lists of
[FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave, which are based on
[OpenSubtitles2018](http://opus.nlpl.eu/OpenSubtitles2018.php). The lists are licensed under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), and so are these two files.

Changes: the lists were shortened, sorted by phone keys and stored in a compact form by `app/tools/makedict.py`.

## Not included, but used

The server guide downloads [Synapse](https://github.com/element-hq/synapse) and
[mautrix-meta](https://github.com/mautrix/meta), which have their own licences. Building the app uses the API jars of
[MicroEmulator](https://repo1.maven.org/maven2/org/microemu/).
