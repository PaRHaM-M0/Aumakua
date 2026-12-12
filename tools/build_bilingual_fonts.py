"""Build licensed Barlow-Latin + Vazirmatn-Persian families. Requires fonttools.

The Persian subset retains its shaping tables; Barlow supplies Latin characters.
Run from the repository root. Sources and generated fonts are SIL OFL.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.ttLib.scaleUpem import scale_upem
from fontTools.merge import Merger

root = Path('app/src/main/res/font')
for weight in ('regular', 'medium', 'semibold', 'bold'):
    source_weight = 'bold' if weight == 'semibold' else weight
    latin = TTFont(root / f'barlow_{weight}.ttf')
    persian = TTFont(root / f'vazirmatn_{source_weight}.ttf')
    scale_upem(persian, latin['head'].unitsPerEm)
    options = subset.Options()
    options.layout_features = ['*']
    subsetter = subset.Subsetter(options=options)
    # Exclude Latin/ASCII so that a duplicate cmap never chooses Vazirmatn Latin.
    subsetter.populate(unicodes=[code for code in persian.getBestCmap()
        if code >= 0x600 and code not in latin.getBestCmap()])
    subsetter.subset(persian)
    with TemporaryDirectory() as temp:
        a, b = Path(temp) / 'latin.ttf', Path(temp) / 'persian.ttf'
        latin.save(a)
        persian.save(b)
        merged = Merger().merge([str(a), str(b)])
        for record in merged['name'].names:
            if record.nameID in (1, 3, 4, 6, 16):
                name = 'AumakuaText' if record.nameID == 6 else 'Aumakua Text'
                record.string = name.encode(record.getEncoding())
        merged.save(root / f'brand_{weight}.ttf')
