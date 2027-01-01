"""Bounded LAN-side source audit. No TV changes; HTTP availability is not quality.

Run from any directory: py -3.12 tools/audit_sources.py --out build/source-audit
Reports retain exact URLs for reproducibility; no upstream lists are modified.
"""
import argparse
import asyncio
import collections
import datetime
import json
import pathlib
import re
import time
import urllib.parse

import aiohttp

ROOT = pathlib.Path(__file__).resolve().parents[1]


def parse(text):
    rows, info = [], ""
    for raw in text.lstrip("\ufeff").splitlines():
        line = raw.strip()
        if line.startswith("#EXTINF:"):
            info = line
        elif line.startswith(("http://", "https://")):
            rows.append({"url": line, "info": info, "name": info.rsplit(",", 1)[-1]})
            info = ""
    return rows


def media(data):
    if len(data) < 1024:
        return False
    start = data[:128].lstrip().lower()
    if start.startswith((b"<html", b"<!doctype", b"<?xml", b'{"', b'[{')):
        return False
    if data.startswith(b"FLV"):
        return True
    for stride in (188, 192, 204):
        if any(data[i] == data[i + stride] == data[i + 2 * stride] == 71
               for i in range(min(stride, len(data) - 2 * stride))):
            return True
    return any(box in data[4:68] for box in (b"ftyp", b"styp", b"moof", b"sidx", b"emsg", b"mdat"))


class Audit:
    def __init__(self, session):
        self.session = session

    async def get(self, url, cap, stage, prefix=False):
        headers = {"Range": "bytes=0-16383"} if prefix else {}
        async with self.session.get(url, headers=headers, max_redirects=5) as response:
            if response.status not in (200, 206):
                raise ValueError(f"{stage}:HTTP_{response.status}")
            data = bytearray()
            async for chunk in response.content.iter_chunked(min(cap, 16384)):
                data.extend(chunk[:cap - len(data)])
                if len(data) >= cap:
                    if not prefix:
                        raise ValueError(f"{stage}:oversized")
                    break
            return str(response.url), bytes(data)

    async def probe(self, url):
        start, stage = time.monotonic(), "root"
        result = {"url": url, "ok": False}
        try:
            async with asyncio.timeout(12):
                address = url
                for depth in range(4):
                    stage = "root" if depth == 0 else "variant"
                    if re.search(r"\.(ts|flv)(?:\?|$)", address, re.I):
                        final, data = await self.get(address, 16384, stage, True)
                        if not media(data):
                            raise ValueError(f"{stage}:invalid_media")
                        result.update(ok=True, kind="direct", final=final)
                        break
                    # A route without an extension can be an endless MPEG-TS/FLV
                    # stream. Sniff a prefix instead of labelling its size as failure.
                    if not re.search(r"\.(m3u8?|mpd)(?:\?|$)", address, re.I):
                        final, sample = await self.get(address, 16384, stage, True)
                        if media(sample):
                            result.update(ok=True, kind="direct", final=final)
                            break
                    final, data = await self.get(address, 512 * 1024, stage)
                    text = data.decode("utf-8-sig", errors="replace").strip()
                    if not text.startswith("#EXTM3U"):
                        raise ValueError(f"{stage}:not_m3u")
                    lines = [line.strip() for line in text.splitlines()]
                    variants = [urllib.parse.urljoin(final, lines[i+1])
                                for i, line in enumerate(lines[:-1])
                                if line.startswith("#EXT-X-STREAM-INF:") and not lines[i+1].startswith("#")]
                    if variants:
                        address = variants[0]
                        continue
                    segments = [urllib.parse.urljoin(final, line) for line in lines if line and not line.startswith("#")]
                    if not segments or "#EXTINF:" not in text:
                        raise ValueError(f"{stage}:empty_hls")
                    stage = "segment"
                    segment_url, sample = await self.get(segments[-1], 16384, stage, True)
                    encrypted = bool(re.search(r'#EXT-X-KEY:.*METHOD=(?!NONE)[^,]+', text))
                    if not media(sample) and not (encrypted and len(sample) >= 1024
                            and not sample.lstrip().startswith((b"<", b"{"))):
                        raise ValueError("segment:invalid_media")
                    result.update(ok=True, kind="hls", final=final, segment=segment_url,
                                  encrypted=encrypted, endlist="#EXT-X-ENDLIST" in text)
                    break
                else:
                    raise ValueError("variant:nesting_limit")
        except Exception as error:
            result["error"] = str(error) or type(error).__name__
            result["stage"] = stage
        result["seconds"] = round(time.monotonic() - start, 3)
        return result


async def run(args):
    out = pathlib.Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    rows = {}
    for name in ("public-cn.m3u", "public-candidates-v2.m3u", "public-candidates-v3.m3u"):
        for row in parse((ROOT / "assets" / name).read_text("utf-8")):
            rows.setdefault(row["url"], {**row, "files": []})["files"].append(name)
    save = lambda name, data: (out / name).write_text(json.dumps(data, ensure_ascii=False, indent=2), "utf-8")
    save("inventory.json", list(rows.values()))
    connector = aiohttp.TCPConnector(limit=args.parallel, limit_per_host=2)
    timeout = aiohttp.ClientTimeout(total=12, connect=4, sock_read=5)
    headers = {"User-Agent": "SimpleLiveTV/1.0", "Accept-Encoding": "identity", "Cache-Control": "no-cache"}
    rounds = []
    started = time.monotonic()
    async with aiohttp.ClientSession(connector=connector, timeout=timeout, headers=headers, trust_env=False) as session:
        auditor = Audit(session)
        # Inventory feeds are checked separately, not mistaken for video streams.
        source = (ROOT / "src/com/tv/simplelive/SourceInspector.java").read_text("utf-8")
        feed_urls = re.findall(r'"(https://[^" ]+)"', source.split("interface Stop")[0])
        feeds = []
        for wave in range(1, 4):
            async def feed(url):
                row = {"url": url, "round": wave}
                try:
                    final, data = await auditor.get(url, 4 * 1024 * 1024, "feed")
                    entries = parse(data.decode("utf-8-sig", errors="replace"))
                    row.update(ok=bool(entries), entries=len(entries), final=final)
                    if entries and wave == 1:
                        (out / ("feed-" + str(feed_urls.index(url)) + ".m3u")).write_bytes(data)
                except Exception as error:
                    row.update(ok=False, error=str(error) or type(error).__name__)
                return row
            feeds.extend(await asyncio.gather(*(feed(url) for url in feed_urls)))
            save("feeds.json", feeds)
            gate = asyncio.Semaphore(args.parallel)
            hosts = collections.defaultdict(lambda: asyncio.Semaphore(2))
            async def probe(url):
                # Queue time must not consume the per-route network timeout.
                async with hosts[urllib.parse.urlsplit(url).hostname]:
                    async with gate:
                        return await auditor.probe(url)
            results = []
            for task in asyncio.as_completed([probe(url) for url in rows]):
                item = await task
                results.append(item)
                if len(results) % 50 == 0:
                    print(f"round={wave} done={len(results)}/{len(rows)} reachable={sum(x['ok'] for x in results)} elapsed={time.monotonic()-started:.1f}s", flush=True)
            rounds.append(results)
            save(f"round-{wave}.json", results)
            print(f"round={wave} COMPLETE reachable={sum(x['ok'] for x in results)}/{len(rows)} elapsed={time.monotonic()-started:.1f}s", flush=True)
    by_url = {url: [next(item for item in wave if item["url"] == url) for wave in rounds] for url in rows}
    summary = {"at": datetime.datetime.now().astimezone().isoformat(), "parallel": args.parallel,
               "per_host": 2, "routes": len(rows), "seconds": round(time.monotonic()-started, 2),
               "reachable_any": sum(any(item["ok"] for item in tests) for tests in by_url.values()),
               "reachable_all": sum(all(item["ok"] for item in tests) for tests in by_url.values()),
               "never_reachable": sum(not any(item["ok"] for item in tests) for tests in by_url.values()),
               "failure_counts": dict(collections.Counter(item.get("error", "ok") for wave in rounds for item in wave)),
               "routes_detail": [{**rows[url], "tests": tests} for url, tests in by_url.items()]}
    save("summary.json", summary)
    print(json.dumps({key: value for key, value in summary.items() if key != "routes_detail"}, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", default=str(ROOT / "build/source-audit"))
    parser.add_argument("--parallel", type=int, default=16)
    args = parser.parse_args()
    if not 1 <= args.parallel <= 32:
        parser.error("parallel must be 1..32")
    asyncio.run(run(args))
