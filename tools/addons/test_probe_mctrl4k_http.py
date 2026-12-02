"""Offline checks using a captured MCTRL4K response; never contacts equipment."""
import json
from pathlib import Path
import unittest
from urllib.parse import parse_qsl, urlsplit
import probe_mctrl4k_http as probe


class MctrlReadOnlyTest(unittest.TestCase):
    def setUp(self):
        self.raw = json.loads((Path(__file__).parent / 'fixtures/mctrl4k-v1.3.0.0-pattern.json').read_text('utf-8'))

    def test_real_pattern_response_does_not_turn_retained_timing_into_live_input(self):
        data = probe.decode(self.raw, 'V1.3.0.0')
        self.assertEqual('test-pattern', data['displayMode'])
        self.assertEqual(4.7, data['voltageV'])
        self.assertEqual(60, data['configuredScreenTiming']['refreshHz'])
        self.assertEqual(2688, data['configuredScreenTiming']['width'])
        self.assertIsNone(data['inputChannel1Timing'])
        self.assertIsNone(data['inputChannel2Timing'])
        self.assertEqual(list(range(1, 13)), [p['port'] for p in data['ledPorts'] if p['webIndicator'] is True])
        self.assertNotIn('backupPortPairs', data)

    def test_errors_missing_fields_and_wrong_firmware_do_not_become_valid_samples(self):
        for field in probe.KEYS:
            broken = dict(self.raw); del broken[field]
            with self.subTest(field=field), self.assertRaises(ValueError):
                probe.decode(broken, 'V1.3.0.0')
        for key, value in [('ERRC', '3'), ('asaa', 'V1.3.0.1'), ('aaat', 'NaN')]:
            broken = dict(self.raw); broken[key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                probe.decode(broken, 'V1.3.0.0')

    def test_unknown_indicator_is_not_converted_to_false(self):
        self.raw['aabv'] = '2'
        self.assertIsNone(probe.decode(self.raw, 'V1.3.0.0')['ledPorts'][15]['webIndicator'])

    def test_real_unplugged_primary_is_distinct_from_connected_reserve(self):
        raw = json.loads((Path(__file__).parent / 'fixtures/mctrl4k-v1.3.0.0-port9-off.json').read_text('utf-8'))
        data = probe.decode(raw, 'V1.3.0.0')
        self.assertIs(False, data['ledPorts'][8]['webIndicator'])
        self.assertIs(True, data['ledPorts'][15]['webIndicator'])
        self.assertEqual('0', data['globalBackupFlagRaw'])
        # This global zero coexists with operator-confirmed working redundancy.
        self.assertNotIn('backupActive', data)

    def test_url_matches_read_only_vendor_shape_and_has_no_unvalidated_key(self):
        url = urlsplit(probe.read_url('192.168.1.12')); query = parse_qsl(url.query)
        self.assertEqual('/page/panel/leds.cgi', url.path)
        self.assertEqual([('ReadWrite', '0'), ('DevidIndex', '0')], query[:2])
        self.assertEqual([(key, '0') for key in probe.KEYS], query[2:-2])
        self.assertEqual(['anticache', '_'], [key for key, _ in query[-2:]])
        for invalid in ('example.com', '192.168.1.12/?ReadWrite=1', '8.8.8.8', '224.0.0.1', '0.0.0.0'):
            with self.subTest(target=invalid), self.assertRaises(ValueError):
                probe.read_url(invalid)

    def test_redirect_is_rejected(self):
        with self.assertRaises(ValueError):
            probe.NoRedirect().redirect_request(None, None, 302, '', {}, 'http://192.168.1.12/?ReadWrite=1')

    def test_midchain_loss_fixture_does_not_claim_card_count_or_healthy_chain(self):
        # Operator confirmed two dark cabinets on port 10, while all controller
        # links and the fast-configuration receiving-card flag remained on.
        raw = json.loads((Path(__file__).parent / 'fixtures/mctrl4k-v1.3.0.0-midchain-loss.json').read_text('utf-8'))
        data = probe.decode(raw, 'V1.3.0.0', extended=True)
        self.assertIs(True, data['ledPorts'][9]['webIndicator'])
        self.assertEqual('1', data['extraRaw']['akdg'])
        self.assertEqual('1', data['extraRaw']['acaa'])
        self.assertNotIn('connectedCabinetCount', data)
        self.assertNotIn('chainHealthy', data)
        del raw['akdg']
        with self.assertRaises(ValueError):
            probe.decode(raw, 'V1.3.0.0', extended=True)

    def test_extended_url_keeps_all_keys_in_read_mode(self):
        query = parse_qsl(urlsplit(probe.read_url('192.168.1.12', extended=True)).query)
        self.assertEqual([('ReadWrite', '0'), ('DevidIndex', '0')], query[:2])
        self.assertEqual([(key, '0') for key in probe.KEYS + probe.EXTRA_KEYS], query[2:-2])


if __name__ == '__main__':
    unittest.main()
