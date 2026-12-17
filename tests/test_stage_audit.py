"""Small regression checks for the audit, with no external model or recordings."""
import random
import unittest
from compare_transcript import distance, words
from stage_audit import change, edits, instrument, metrics

class AuditTests(unittest.TestCase):
    def test_alignment(self):
        self.assertEqual(edits(['one'], []), (1,0,1,0))
        self.assertEqual(edits([], ['two']), (1,0,0,1))
        self.assertEqual(edits(['one'], ['two']), (1,1,0,0))
        rng = random.Random(42)
        for _ in range(80):
            a,b = [[rng.randrange(6) for _ in range(rng.randrange(17))] for _ in range(2)]
            total, *parts = edits(a,b)
            self.assertEqual(sum(parts),total)
            self.assertEqual(distance(a,b),total)

    def test_sensitive_scoring(self):
        ref = words('Yeah uh I think so.')
        result = metrics(ref,'Yeah I think so','Yeah uh I think so','I think so')
        self.assertEqual((result['words'],result['live']), (5,1))
        self.assertEqual((result['filtered_words'],result['filtered_live']), (4,0))
        self.assertEqual((result['decoder'],result['history']), (2,0))
        self.assertEqual(result['decoder_to_live'],1)

    def test_test_only_patches(self):
        for source in ('missing','hook hook'):
            with self.assertRaises(RuntimeError):
                change(source,'hook','new')
        for hold in range(3):
            source = instrument(None,hold)
            self.assertIn('audit.all',source)
            self.assertIn('audit.raw',source)
            self.assertEqual('int prevLimit=' in source,hold != 0)

if __name__ == '__main__':
    unittest.main()
