"""Export the public SCM mission browser into the existing offline mission asset."""

import argparse
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
import json
from pathlib import Path
import subprocess
import tempfile
import time
from urllib.parse import urlencode

from gen_blueprint_missions import BASE, _MISSION_TOKEN, _clean_placeholders

PAGE = "https://flowcld.xyz/search/missions"
ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets/blueprint"


def get(route, **params):
    url = f"{BASE}/product/blueprint/{route}?{urlencode(params)}"
    response = subprocess.check_output([
        "curl", "--fail", "--silent", "--show-error", "--retry", "3",
        "--max-time", "40", "-H", "tenant-id: 1", url,
    ])
    doc = json.loads(response)
    if doc.get("code") != 0:
        raise ValueError(f"{route} returned code {doc.get('code')}")
    return doc["data"]


def fetch_catalog():
    rows = []
    total = None
    page = 1
    while total is None or len(rows) < total:
        data = get("mission-page", pageNo=page, pageSize=100, rankMode="accessible",
                   sortField="title", sortOrder="asc", language="CN")
        if total is None:
            total = data["total"]
        if not data["list"] or data["total"] != total:
            raise ValueError(f"Incomplete or changing mission list on page {page}")
        rows.extend(data["list"])
        page += 1
    ids = [row["missionGuid"] for row in rows]
    if not total or len(ids) != total or len(set(ids)) != total:
        raise ValueError("Mission total does not match distinct list IDs")

    def fetch_detail(guid):
        row = get("mission-by-guid", guid=guid, language="CN")
        if row["missionGuid"] != guid:
            raise ValueError(f"Detail identity mismatch for {guid}")
        return row

    with ThreadPoolExecutor(max_workers=4) as pool:
        return list(pool.map(fetch_detail, ids))


def field(row, key, expected):
    value = row.get(key)
    if value is None:
        return expected()
    if isinstance(value, str):
        value = json.loads(value)
    if not isinstance(value, expected):
        raise ValueError(f"Unexpected {key} in {row.get('missionGuid')}")
    return value


def select(row, names):
    return {key: row[key] for key in names.split() if row.get(key) is not None}


def localized(text):
    return _MISSION_TOKEN.sub(lambda m: _clean_placeholders(m.group()), text)


def convert(row, debug_name):
    result = select(row, "category missionType missionTypeCn title titleCn description descriptionCn "
                         "factionGuid factionName factionNameCn canBeShared illegal onceOnly "
                         "timeToComplete rewardUec buyIn rewardChance")
    result["id"] = row["missionGuid"]
    if debug_name:
        result["debugName"] = debug_name
    if "isCombatMission" in row:
        result["isCombat"] = row["isCombatMission"]
    for key in ("titleCn", "descriptionCn"):
        if key in result:
            result[key] = localized(result[key])
    result.update(select(field(row, "availability", dict), "hasPersonalCooldown personalCooldownTime "
                         "abandonedCooldownTime maxPlayersPerInstance availableInPrison "
                         "canReacceptAfterAbandoning canReacceptAfterFailing hideInMobiGlas"))
    result.update(select(field(row, "acceptanceContext", dict), "pyroRegion"))
    result["availableSystems"] = field(row, "systems", list)
    for key in ("locations", "destinations"):
        result[key] = [select(loc, "name nameCn type system systemCn planet moon")
                       for loc in field(row, key, list) if loc.get("name")]
    for key in ("minStanding", "maxStanding"):
        rank = field(row, key, dict)
        if rank:
            result[key] = select(rank, "name guid minReputation scopeName scopeGuid includeWhenSharing "
                                       "scopeDisplayName scopeDisplayNameCn")
            if rank.get("rankNameCn"):
                result[key]["nameCn"] = rank["rankNameCn"]
    rewards = []
    for reward in field(row, "factionRewards", list):
        data = select(reward, "amount factionGuid scopeGuid factionName factionNameCn scopeName")
        if reward.get("scopeDisplayName"):
            data["scopeName"] = reward["scopeDisplayName"]
        if reward.get("scopeDisplayNameCn"):
            data["scopeNameCn"] = reward["scopeDisplayNameCn"]
        rewards.append(data)
    result["factionRewards"] = rewards
    pools = {}
    for bp in field(row, "rewardBlueprints", list):
        if bp.get("poolGuid"):
            pool = pools.setdefault(bp["poolGuid"], dict(blueprintPool=bp["poolGuid"]))
            if bp.get("poolName"):
                pool["poolName"] = bp["poolName"]
    result["blueprintRewards"] = list(pools.values())
    conditions = field(row, "prerequisites", dict)
    for key in ("locality", "locations", "resolvedLocations"):
        if isinstance(conditions.get(key), list):
            conditions[key] = [{"name": entry} if isinstance(entry, str) else entry for entry in conditions[key]]
    names = defaultdict(list)
    for link in field(row, "prerequisiteContracts", list):
        tag = link.get("completionTag")
        name = link.get("titleCn") or link.get("title")
        if name:
            name = localized(name)
        if tag and name and not link.get("isCurrent") and name not in names[tag]:
            names[tag].append(name)
    if names:
        conditions["contractTitlesByTag"] = names
    result["prerequisites"] = conditions
    return {k: v for k, v in result.items() if v is not None and v != []}


def export(rows, previous, version):
    debug_names = {}
    for row in rows:
        for key in ("prerequisiteContracts", "linkedIntros", "requiredIntros"):
            for ref in field(row, key, list):
                if ref.get("id") and ref.get("debugName"):
                    debug_names[ref["id"]] = ref["debugName"]
    missions = {}
    for row in rows:
        guid = row["missionGuid"]
        if not guid or guid in missions:
            raise ValueError("Missing or duplicate mission ID")
        # The page omits the internal name on its own record. Keep known search aliases by GUID.
        alias = debug_names.get(guid) or previous.get(guid, {}).get("debugName")
        missions[guid] = convert(row, alias)
    if not missions:
        raise ValueError("Empty mission catalog")
    return {"version": version, "generatedAt": int(time.time()), "source": {"page": PAGE},
            "missions": missions}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", type=int, required=True)
    parser.add_argument("--out-dir", type=Path, default=ASSETS)
    args = parser.parse_args()
    dest = args.out_dir / "scmdb_missions.json"
    prior_path = dest if dest.exists() else ASSETS / dest.name
    previous = json.loads(prior_path.read_bytes())
    if args.version <= previous["version"]:
        parser.error("Choose a version greater than the previous snapshot")
    doc = export(fetch_catalog(), previous["missions"], args.version)
    args.out_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=args.out_dir) as tmp:
        staged = Path(tmp) / dest.name
        staged.write_text(json.dumps(doc, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
        staged.replace(dest)
    print(f"Exported {len(doc['missions'])} missions to {dest}")


if __name__ == "__main__":
    main()
