#!/usr/bin/env python3
"""Check the JNI/WebView ABI in an actual R8-optimized APK using the Android SDK."""
import argparse
from functools import cache
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[2]

# These descriptors are the external ABI used by source/android.cpp and scripts
# in WebViews. Check DEX definitions, not just the optimizer's configuration.
JNI = {
    'sk.breviar.android.Server': (
        'main(Ljava/io/FileDescriptor;Ljava/io/FileDescriptor;Ljava/lang/String;)Ljava/lang/String;',
        'createPipe()[Ljava/io/FileDescriptor;',
        'reader(Ljava/lang/String;Ljava/io/FileDescriptor;)V',
        'checkfile(Ljava/lang/String;)I',
    ),
    'sk.breviar.android.FdInputStream': ('closefd(Ljava/io/FileDescriptor;)V',),
    'sk.breviar.android.FdOutputStream': ('closefd(Ljava/io/FileDescriptor;)V',),
}
BRIDGES = {
    'sk.breviar.android.Breviar$Bridge': ('pageUp()V', 'pageDown()V', 'scrollReady(J)V'),
    'sk.breviar.android.DialogActivity$Bridge': (
        'pageUp()V', 'pageDown()V', 'openTTSSettings()V', 'openIntent(Ljava/lang/String;)V',
    ),
    'sk.breviar.android.HeadlessWebview$Bridge': ('callback([Ljava/lang/String;)V',),
    'sk.breviar.android.TapNavigation': (
        'settings()Ljava/lang/String;', 'ready(Ljava/lang/String;)V',
        'begin(Ljava/lang/String;J)V', 'perform(Ljava/lang/String;JLjava/lang/String;)V',
    ),
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('mapping', type=Path)
    parser.add_argument('--apkanalyzer', default='apkanalyzer', help='Android SDK apkanalyzer executable')
    args = parser.parse_args()

    mapping = args.mapping.read_text()
    assert '# compiler: R8' in mapping, 'Expected an R8 release mapping file'
    classes = dict(re.findall(r'^(\S+) -> (\S+):$', mapping, re.MULTILINE))
    assert any(name.startswith('sk.breviar.android.') and name != renamed
               for name, renamed in classes.items()), 'App code was not obfuscated'

    def analyze(*command):
        return subprocess.check_output([args.apkanalyzer, *command, str(args.apk)], text=True)

    @cache
    def code(name):
        return analyze('dex', 'code', '--class', name)

    def method(name, descriptor):
        match = re.search(r'^\.method [^\n]* ' + re.escape(descriptor)
                          + r'\n(.*?)^\.end method', code(name), re.MULTILINE | re.DOTALL)
        assert match, f'Missing or renamed method: {name}.{descriptor}'
        return match.group()

    for name, descriptors in JNI.items():
        assert classes.get(name) == name, f'JNI class was renamed: {name}'
        for descriptor in descriptors:
            method(name, descriptor)
    print('JNI: all 3 class names and 6 method descriptors preserved')

    for name, descriptors in BRIDGES.items():
        assert name in classes, f'Missing JavaScript bridge: {name}'
        for descriptor in descriptors:
            body = method(classes[name], descriptor)
            assert '.annotation runtime Landroid/webkit/JavascriptInterface;' in body, (
                f'Missing JavaScript annotation: {name}.{descriptor}')
    print('WebViews: all 12 JavaScript method names, descriptors and annotations preserved')

    resources = set(analyze('resources', 'names', '--type', 'string', '--config', 'default',
                            '--package', 'sk.breviar.android').splitlines())
    strings = ET.parse(ROOT / 'android/res/values/strings.xml')
    languages = {node.attrib['name'] for node in strings.findall('string')
                 if node.attrib['name'].startswith('lang_')}
    assert languages <= resources, f'Missing language resources: {sorted(languages - resources)}'
    print(f'Resources: all {len(languages)} language labels preserved')

    with zipfile.ZipFile(args.apk) as apk:
        dex_size = sum(info.file_size for info in apk.infolist()
                       if re.fullmatch(r'classes\d*\.dex', info.filename))
    print(f'Uncompressed DEX: {dex_size:,} bytes ({dex_size / 1_000_000:.2f} MB)')


if __name__ == '__main__':
    main()
