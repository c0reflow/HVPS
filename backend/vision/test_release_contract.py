"""Host regressions for empty datasets and exact manual candidate boundaries."""
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
import numpy as np
import matcher

class ReleaseContractTests(unittest.TestCase):
    def test_empty_cached_dataset_returns_complete_decision(self):
        with tempfile.TemporaryDirectory() as td:
            cache=Path(td)/'cache.npz'
            np.savez(cache)
            cache.with_suffix('.meta.json').write_text(json.dumps({'landmarks':[]}))
            with patch.object(matcher,'resize_gray',return_value=np.zeros((32,32),np.uint8)), patch.object(matcher,'extract_sift',return_value=(np.zeros((32,2)),np.zeros((32,128),np.float32))):
                result=matcher.match_query(Path(td)/'query.jpg',Path(td)/'manifest.json',cache,lat=23,lon=90,min_radius_m=50,adaptive_radius=False)
            self.assertEqual(result['decisionState'],'INSUFFICIENT_REFERENCE_DATA')
            self.assertEqual(result['searchRadiusM'],50)
            self.assertEqual(result['candidateCount'],0)
            self.assertNotIn('lat',result)

    def test_manual_radius_excludes_reference_outside_boundary(self):
        near={'id':'near','lat':0,'lon':0.0001,'uncertaintyM':500}
        far={'id':'far','lat':0,'lon':0.001,'uncertaintyM':500}
        selected,_=matcher.filter_candidates([near,far],0,0,50)
        self.assertEqual([item[0]['id'] for item in selected],['near'])

    def test_manual_radius_does_not_adapt_to_reported_accuracy(self):
        self.assertEqual(matcher.compute_search_radius(200,50,False),50)
        self.assertEqual(matcher.compute_search_radius(200,100,True),400)

if __name__=='__main__': unittest.main()
