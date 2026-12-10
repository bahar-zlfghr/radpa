"""Import the local Kibana CSV export and register its Discover data view."""
import csv
import json
import sys
from datetime import datetime
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from zoneinfo import ZoneInfo

INDEX = "radpa-init-issues"
ELASTIC = "http://elasticsearch:9200"
KIBANA = "http://kibana:5601"
TEHRAN = ZoneInfo("Asia/Tehran")


def request(method, url, body=None):
    bulk = isinstance(body, bytes)
    payload = body if bulk or body is None else json.dumps(body).encode()
    headers = {"Content-Type": "application/x-ndjson" if bulk else "application/json",
               "kbn-xsrf": "issue-seed"}
    with urlopen(Request(url, payload, headers, method=method), timeout=90) as response:
        return json.load(response)


def exists(url):
    try:
        request("GET", url)
        return True
    except HTTPError as error:
        if error.code != 404:
            raise
        return False


def import_issues(path):
    with open(path, newline="", encoding="utf-8-sig") as source:
        reader = csv.DictReader(source, strict=True)
        headers = reader.fieldnames or []
        if not {"_id", "_index", "@timestamp", "message"} <= set(headers):
            raise ValueError("Missing required Kibana export columns")

        # Kibana exports both base fields and their .text multi-fields.
        fields = [key for key in headers if not key.startswith("_") and not key.endswith(".text")]
        properties = {key: {"type": "keyword", "ignore_above": 8191} for key in fields}
        for key in ("message", "error.exception.message"):
            properties[key] = {"type": "text"}
        properties["@timestamp"] = {"type": "date"}
        properties["source_index"] = {"type": "keyword"}
        index_url = f"{ELASTIC}/{INDEX}"
        if not exists(index_url):
            request("PUT", index_url, {"mappings": {"properties": properties}})

        batch = []
        count = 0
        for row in reader:
            if None in row or None in row.values() or not row["_id"] or not row["_index"]:
                raise ValueError(f"Incomplete CSV record ending on line {reader.line_num}")
            document = {key: row[key] for key in fields if row[key] not in ("", "-")}
            timestamp = datetime.strptime(row["@timestamp"], "%b %d, %Y @ %H:%M:%S.%f")
            document["@timestamp"] = timestamp.replace(tzinfo=TEHRAN).isoformat()
            document["source_index"] = row["_index"]
            doc_id = row["_index"] + "/" + row["_id"]
            batch.extend([json.dumps({"index": {"_id": doc_id}}), json.dumps(document)])
            count += 1
            if len(batch) == 200:
                write_batch(index_url, batch)
                batch.clear()
        if batch:
            write_batch(index_url, batch)
    return count


def write_batch(index_url, lines):
    result = request("POST", index_url + "/_bulk?refresh=wait_for",
                     ("\n".join(lines) + "\n").encode())
    if result["errors"]:
        statuses = [item["index"]["status"] for item in result["items"] if "error" in item["index"]]
        raise RuntimeError(f"Elasticsearch bulk import failed with item statuses {statuses}")


if __name__ == "__main__":
    count = import_issues(sys.argv[1])
    if not exists(f"{KIBANA}/api/data_views/data_view/{INDEX}"):
        request("POST", f"{KIBANA}/api/data_views/data_view",
                {"data_view": {"id": INDEX, "title": INDEX, "name": "Initial issue events"}})
    print(f"Imported {count} events into {INDEX}. Open Initial issue events in Kibana Discover.")
