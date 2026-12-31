"""Publish only numeric, measured instrumentation storage categories in a separate CI step."""
import json
from pathlib import Path

for file in sorted(Path('device-smoke').rglob('storage-*.json')):
    data = json.loads(file.read_text())
    measured = {key: value for key, value in data.items()
                if key in ('api', 'runtime_bytes', 'staging_bytes', 'cache_bytes', 'records_bytes')
                and isinstance(value, int) and value >= 0}
    print('::notice title=Measured app storage::' + json.dumps(measured))
