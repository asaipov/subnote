"""Restore build-time dependencies when working from the compact source-only archive."""
import hashlib, urllib.request, os
from pathlib import Path
os.chdir(Path(__file__).parent)
deps={'lib/jackson-datatype-jsr310.jar': ('com/fasterxml/jackson/datatype/jackson-datatype-jsr310/2.19.2/jackson-datatype-jsr310-2.19.2.jar', '9709f43e0fa5625633ee66db6c078fb1e8c7ca02092696ba95ea785dbf0fa6a1'), 'lib/fsrs.jar': ('io/github/open-spaced-repetition/fsrs/1.0.0/fsrs-1.0.0.jar', 'ddb3f34e99cc5c1e36bafceed6526b8dbb43ebc4d3c19df747f5d587022612df'), 'lib/jackson-databind.jar': ('com/fasterxml/jackson/core/jackson-databind/2.19.2/jackson-databind-2.19.2.jar', '0a1bd4e9b0d670e632d40ee8c625ad376233502f03c2f5889baea95d025b47a7'), 'lib/jackson-annotations.jar': ('com/fasterxml/jackson/core/jackson-annotations/2.19.2/jackson-annotations-2.19.2.jar', 'e516743a316dcf83c572ffc9cb6e8c5e8c134880c8c5155b02f7b34e9c5dc3cf'), 'lib/sqlite.jar': ('org/xerial/sqlite-jdbc/3.50.3.0/sqlite-jdbc-3.50.3.0.jar', 'a3f53a2aa15ae9425a9e793bbe9c8e5288febeb4b65ef5c1a4e80d4c2045cf08'), 'lib/jackson-core.jar': ('com/fasterxml/jackson/core/jackson-core/2.19.2/jackson-core-2.19.2.jar', 'aa77eaf29293a868c47372194f7c5287d77d9370b04ea25d3fffc1e4904b5880')}
for filename,(coordinate,sha) in deps.items():
    path=Path(filename)
    if path.exists() and hashlib.sha256(path.read_bytes()).hexdigest()==sha:continue
    with urllib.request.urlopen("https://repo.maven.apache.org/maven2/"+coordinate,timeout=60) as response:
        data=response.read()
    if hashlib.sha256(data).hexdigest()!=sha:raise ValueError("Invalid checksum "+filename)
    path.write_bytes(data)
