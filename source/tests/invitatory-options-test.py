#!/usr/bin/env python3
"""The optional preparation prayer has its own Invitatory visibility switch."""
from html import unescape
import os
from pathlib import Path
import re
import subprocess
import sys
import unittest
from urllib.parse import parse_qsl, urlencode, urlsplit

ROOT = Path(__file__).resolve().parents[2]
CGI = Path(sys.argv.pop(1)).resolve() if len(sys.argv) > 1 else ROOT / 'l.cgi'
INTRODUCTION = 2097152
PRAYERS = {
    'sk': ('Pane, otvor mi ústa, aby som velebil', 'Pane, otvor moje pery.'),
    'cz': ('Otevři, Bože, má ústa, ať chválím', 'Pane, otevři mé rty.'),
    'c2': ('Otevři, Bože, má ústa, ať chválím', 'Pane, otevři mé rty.'),
    'la': ('Aperi, Dómine, os meum ad benedicéndum', 'Dómine, lábia mea apéries.'),
    'hu': ('Nyisd meg Uram, ajkamat neved dicséretére', 'Nyisd meg, Uram, ajkamat,'),
    'is': ('Drottinn, opnaðu munn minn til að vegsama', 'Drottinn, ljúk upp vörum mínum.'),
    'es': ('Abre, Señor, mi boca para bendecir', 'Señor, ábreme los labios.'),
    'az': ('Ya Rəbb, ağzımı aç ki, müqəddəs adını', 'Ey Rəbb, Sən dilimi aç,'),
}


def render(**parameters):
    query = dict(qt='pdt', d=10, m=11, r=2026, j='sk', p='mi',
                 o0=0, o1=0, o2=512, o6=0)
    query.update(parameters)
    query = {key: value for key, value in query.items() if value is not None}
    return subprocess.check_output(
        [str(CGI)], cwd=ROOT / 'source', timeout=30,
        env=dict(os.environ, REQUEST_METHOD='GET',
                 QUERY_STRING=urlencode(query))).decode('utf-8')


def follow(html):
    links = [unescape(href) for href in re.findall(r'<a href="([^"]+)"', html)]
    link = next(href for href in links if urlsplit(href).fragment == 'ZOBRAZ-INVITAT-UVOD')
    return render(**dict(parse_qsl(urlsplit(link).query)))


class InvitatoryOptionsTest(unittest.TestCase):
    def test_preparation_prayer_is_independent_of_rubrics_and_honored_by_tts(self):
        for language, (introduction, response) in PRAYERS.items():
            for voice in (0, 256):
                for rubrics in (0, 2):
                    for enabled in (False, True):
                        with self.subTest(language=language, voice=voice,
                                          rubrics=rubrics, enabled=enabled):
                            html = render(j=language, o0=voice,
                                          o1=rubrics | (INTRODUCTION if enabled else 0))
                            self.assertEqual(introduction in html, enabled)
                            self.assertIn(response, html)
                            self.assertIn('class="psalm-name"', html)
                            self.assertNotIn('{INVITAT-UVOD', html)

    def test_inline_toggle_round_trip_preserves_other_parts_and_psalm(self):
        for language, (introduction, _) in PRAYERS.items():
            for rubrics in (0, 2):
                with self.subTest(language=language, rubrics=rubrics):
                    # Retain unrelated parts and a non-default Invitatory psalm.
                    original = rubrics | 1048576 | 8
                    hidden = render(j=language, o1=original, o6=20)
                    shown = follow(hidden)
                    self.assertIn(introduction, shown)
                    self.assertIn('o1=' + str(original) + '&amp;', shown)
                    self.assertIn('o6=20', shown)
                    self.assertEqual(re.findall(r'<div class="psalm-name">(.*?)</div>', hidden),
                                     re.findall(r'<div class="psalm-name">(.*?)</div>', shown))
                    hidden_again = follow(shown)
                    self.assertNotIn(introduction, hidden_again)

    def test_force_parameter_overrides_the_word(self):
        for enabled in (0, 1):
            with self.subTest(enabled=enabled):
                html = render(o1=(1 - enabled) * INTRODUCTION, of1iu=enabled)
                self.assertEqual(PRAYERS['sk'][0] in html, bool(enabled))

    def test_hidden_intro_omits_its_rubric_and_separator(self):
        hidden = render(o1=2)
        shown = render(o1=2 | INTRODUCTION)
        rubric = 'Keď sa ofícium koná individuálne'
        self.assertNotIn(rubric, hidden)
        self.assertIn(rubric, shown)
        self.assertIn('(zobraziť úvodnú modlitbu v invitatóriu)', hidden)
        self.assertIn('(skryť úvodnú modlitbu v invitatóriu)', shown)
        start = hidden.index('<a name="ZOBRAZ-INVITAT-UVOD">')
        end = hidden.index('<div class="respons">', start)
        self.assertNotIn('<hr ', hidden[start:end])

    def test_settings_work_when_inline_options_are_disabled(self):
        for enabled in (False, True):
            with self.subTest(enabled=enabled):
                html = render(o2=0, o1=INTRODUCTION if enabled else 0)
                self.assertEqual(PRAYERS['sk'][0] in html, enabled)
                self.assertNotRegex(html, r'href="[^"]*#ZOBRAZ-INVITAT-UVOD"')
                overview = render(qt='pdnes', p=None, o2=0,
                                  o1=INTRODUCTION if enabled else 0)
                checkbox = re.search(r'<input type="checkbox"[^>]*name="of1iu"[^>]*>', overview)
                self.assertIsNotNone(checkbox)
                self.assertEqual('checked="checked"' in checkbox[0], enabled)


if __name__ == '__main__':
    unittest.main()
