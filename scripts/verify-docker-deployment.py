"""End-to-end deployment with ONLY a compose.yaml in a fresh directory.

Run on a disposable Docker host. Cleanup is restricted to this script's unique CI project.
Passwords and tokens are captured in memory and are never printed or written to reports.
"""
import datetime
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
import uuid


ROOT = Path(__file__).resolve().parents[1]


def main():
    project = "vaccine-ci-" + uuid.uuid4().hex[:12]
    assert project.startswith("vaccine-ci-")
    environment = dict(os.environ)
    for key in ("DB_PASSWORD", "MYSQL_ROOT_PASSWORD", "JWT_SECRET"):
        environment.pop(key, None)
    environment["WEB_PORT"] = os.environ.get("SMOKE_WEB_PORT", "18080")
    base = "http://127.0.0.1:" + environment["WEB_PORT"]
    report = {}
    with tempfile.TemporaryDirectory(prefix=project) as directory:
        shutil.copyfile(ROOT / "compose.yaml", Path(directory) / "compose.yaml")
        assert [p.name for p in Path(directory).iterdir()] == ["compose.yaml"]

        def compose(*arguments, capture=True):
            result = subprocess.run(["docker", "compose", "--project-name", project, "-f", "compose.yaml", *arguments], cwd=directory, env=environment, text=True, capture_output=capture, check=True)
            return result.stdout if capture else ""

        def request(method, path, data=None, token=None):
            body = None if data is None else json.dumps(data).encode("utf-8")
            headers = {"Content-Type": "application/json"}
            if token:
                headers["Authorization"] = "Bearer " + token
            req = urllib.request.Request(base + "/api/" + path, data=body, headers=headers, method=method)
            try:
                with urllib.request.urlopen(req, timeout=20) as response:
                    value = json.load(response)
            except urllib.error.HTTPError as error:
                raise RuntimeError(f"{method} {path}: HTTP {error.code}") from None
            assert value["code"] == 200, path
            return value["data"]

        def ready():
            for attempt in range(90):
                try:
                    value = request("GET", "ping")
                    assert value["tables"] == 8 and value["business_entities"] == 9 and value["foreign_keys"] == 13
                    return
                except (OSError, AssertionError, RuntimeError):
                    if attempt == 89:
                        raise
                    time.sleep(2)

        def credentials():
            code = """import hashlib,json,pathlib,stat
roots=[pathlib.Path('/db-secrets'),pathlib.Path('/backend-secrets')]
files=[p for root in roots for p in root.iterdir() if p.is_file() and p.name!='.initialize.lock']
assert all(stat.S_IMODE(p.stat().st_mode)==0o400 for p in files)
assert all(p.stat().st_uid==10001 for p in roots[1].iterdir() if p.is_file())
assert (roots[0]/'db-password').read_bytes()==(roots[1]/'spring.datasource.password').read_bytes()
print(json.dumps({str(p):hashlib.sha256(p.read_bytes()).hexdigest() for p in files}))"""
            return json.loads(compose("run", "--rm", "--no-deps", "--entrypoint", "python", "credentials", "-c", code))

        def identity_fingerprints():
            return compose("exec", "-T", "backend", "sh", "-c", "sha256sum /app/runtime/identity-encryption.key /app/runtime/identity-deduplication.key")

        def login(username, password):
            return request("POST", "auth/login", {"username": username, "password": password})

        try:
            compose("config", "--quiet")
            compose("up", "-d", capture=False)
            ready()
            with urllib.request.urlopen(base, timeout=20) as response:
                assert b"/assets/" in response.read(), "Frontend static build not served"
            fingerprints = credentials()
            identity = identity_fingerprints()
            bootstrap = compose("exec", "-T", "backend", "cat", "/app/runtime/simple/bootstrap-admin.txt")
            password = next(line.split("：", 1)[1].strip() for line in bootstrap.splitlines() if line.startswith("初始密码："))
            admin = login("admin", password)["token"]
            accounts = request("GET", "accounts", token=admin)
            assert len(accounts) == 1 and accounts[0]["role"] == "SUPER_ADMIN"
            account_password = "Smoke-" + uuid.uuid4().hex + "!"
            for role, name in (("WAREHOUSE_ADMIN", "warehouse"), ("SCHEDULER", "scheduler"), ("NURSE", "nurse")):
                request("POST", "accounts", {"username": name, "password": account_password, "display_name": "虚构容器验证" + name, "phone": "13800000000", "role": role, "qualification_ref": "虚构资格", "training_ref": "虚构培训"}, admin)
            warehouse = login("warehouse", account_password)["token"]
            scheduler = login("scheduler", account_password)["token"]
            now = request("GET", "business-time", token=admin)["business_time"]
            date = datetime.date.fromisoformat(now[:10]) + datetime.timedelta(days=2)
            slot = request("GET", "timetable-slots", token=admin)["slots"][0]
            room = request("GET", "rooms", token=admin)[0]
            nurse = request("GET", "nurses", token=admin)[0]
            vaccine = request("POST", "vaccines", {"name": "虚构容器验证疫苗", "specification": "1剂/支", "manufacturer": "虚构企业", "license_holder": "虚构持有人", "batch_no": "CONTAINER-SMOKE-001", "expiry_date": str(date + datetime.timedelta(days=730)), "service_category": "NON_PROGRAM"}, warehouse)
            request("POST", "receipts", {"vaccine_id": vaccine["vaccine_id"], "request_key": "CONTAINER-RECEIPT", "voucher_line": "CONTAINER-RECEIPT", "quantity": 20, "packaging": "虚构20支", "source_cdc": "虚构来源", "distributor": "虚构配送", "acceptance_ref": "虚构验收", "temperature_ref": "虚构温度", "received_at": now}, warehouse)
            shift = request("POST", "shifts", {"room_id": room["room_id"], "nurse_id": nurse["nurse_id"], "vaccine_id": vaccine["vaccine_id"], "starts_at": f"{date}T{slot['start']}:00", "ends_at": f"{date}T{slot['end']}:00", "capacity": 8, "service_price": "12.30"}, scheduler)
            shift_id = shift["shift_id"]
            request("POST", f"shifts/{shift_id}/publish", token=scheduler)
            request("POST", "auth/register", {"username": "resident", "password": account_password, "name": "虚构容器居民", "phone": "13800000000", "birth_date": "2000-01-01", "document_type": "PASSPORT", "document_no": "CONTAINER-SMOKE-RESIDENT"})
            resident = login("resident", account_password)["token"]
            ap = request("POST", "appointments", {"shift_id": shift_id, "request_key": "CONTAINER-BOOKING"}, resident)
            assert float(ap["service_price_snapshot"]) == 12.30 and ap["settlement_reference"].startswith("SIM-")
            request("PUT", f"shifts/{shift_id}/service-price", {"service_price": "45.60"}, scheduler)
            request("PUT", f"appointments/{ap['appointment_id']}/settlement-reference", {"settlement_reference": "SIM-CONTAINER-EXTERNAL-001"}, scheduler)
            original = request("GET", "appointments", token=resident)[0]
            assert original["status"] == "BOOKED" and float(original["service_price_snapshot"]) == 12.30
            assert original["settlement_reference"] == "SIM-CONTAINER-EXTERNAL-001"
            balance = request("GET", "inventory-check", token=warehouse)[0]
            assert balance["physical_quantity"] == 20 and balance["reserved_quantity"] == 8 and balance["used_quantity"] == 0
            assert balance["physical_difference"] == 0 and balance["reserved_difference"] == 0
            report.update(single_file_only=True, fresh_install=True, generated_admin_login=True, employee_accounts=True, resident_booking=True, price_snapshot=True, external_reference_not_payment=True, stock_reconciled=True)

            # Recreate all containers, preserving volumes, and change optional seeds.
            compose("down", capture=False)
            environment.update(DB_PASSWORD="changed-seed-must-not-rotate", MYSQL_ROOT_PASSWORD="changed-seed-must-not-rotate", JWT_SECRET="changed-seed-must-not-rotate")
            compose("up", "-d", capture=False)
            ready()
            assert credentials() == fingerprints
            assert identity_fingerprints() == identity
            assert login("admin", password)["role"] == "SUPER_ADMIN"
            resident = login("resident", account_password)["token"]
            restored = request("GET", "appointments", token=resident)[0]
            assert restored["appointment_id"] == ap["appointment_id"]
            assert float(restored["service_price_snapshot"]) == 12.30
            report.update(credentials_preserved=True, identity_keys_preserved=True, database_preserved=True, restart_login=True, result="PASS")
            destination = ROOT / ".runtime/docker-smoke-report.json"
            destination.parent.mkdir(exist_ok=True)
            destination.write_text(json.dumps(report, indent=2), encoding="utf-8")
            print(json.dumps(report))
        except Exception:
            compose("logs", "--no-color", "--tail", "100", capture=False)
            raise
        finally:
            compose("down", "--volumes", "--remove-orphans", capture=False)


if __name__ == "__main__":
    main()
