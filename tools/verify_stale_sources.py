"""Revisit non-advancing HLS tails from audit_sources.py; save bounded fingerprints."""
import argparse
import asyncio
import collections
import hashlib
import json
import pathlib
import time
import urllib.parse
import aiohttp
from audit_sources import Audit


async def main(args):
    report = json.loads(pathlib.Path(args.report).read_text("utf-8"))
    rows = [row for row in report["routes_detail"]
            if all(test["ok"] and test.get("kind") == "hls" for test in row["tests"])
            and len({test.get("segment") for test in row["tests"]}) == 1]
    hosts = collections.defaultdict(lambda: asyncio.Semaphore(2))
    gate = asyncio.Semaphore(16)
    timeout = aiohttp.ClientTimeout(total=12, connect=4, sock_read=5)
    async with aiohttp.ClientSession(connector=aiohttp.TCPConnector(limit=16, limit_per_host=2),
            timeout=timeout, headers={"User-Agent": "SimpleLiveTV/1.0", "Cache-Control": "no-cache"},
            trust_env=False) as session:
        auditor = Audit(session)

        async def one(row):
            async with hosts[urllib.parse.urlsplit(row["url"]).hostname]:
                async with gate:
                    result = {"name": row["name"], "url": row["url"], "monotonic": time.monotonic()}
                    try:
                        current = await auditor.probe(row["url"])
                        result["probe"] = current
                        if current["ok"] and current.get("kind") == "hls":
                            _, manifest = await auditor.get(current["final"], 512*1024, "manifest")
                            _, sample = await auditor.get(current["segment"], 16384, "segment", True)
                            result.update(manifest_sha256=hashlib.sha256(manifest).hexdigest(),
                                          sample_sha256=hashlib.sha256(sample).hexdigest(),
                                          still_same_tail=current["segment"] == row["tests"][0]["segment"])
                    except Exception as error:
                        result["error"] = str(error) or type(error).__name__
                    return result

        results = await asyncio.gather(*(one(row) for row in rows))
    pathlib.Path(args.out).write_text(json.dumps(results, ensure_ascii=False, indent=2), "utf-8")
    print(json.dumps({"checked": len(results), "same_tail": sum(row.get("still_same_tail", False) for row in results)}, ensure_ascii=False))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--report", required=True)
    parser.add_argument("--out", required=True)
    asyncio.run(main(parser.parse_args()))
