"""One-shot credentials initialization; the same code is embedded in compose.yaml."""
import contextlib
import os
from pathlib import Path
import secrets
import tempfile


def permissions(path, mode, uid=0, gid=0):
    if os.name == "posix":
        os.chown(path, uid, gid)
    os.chmod(path, mode)


def read_or_create(path, seed="", length=48, uid=0, gid=0):
    if path.exists():
        value = path.read_text(encoding="utf-8")
    else:
        value = seed or secrets.token_hex(length // 2)
        if not value or any(c in value for c in "\r\n\0"):
            raise ValueError("Credential contains unsupported characters")
        descriptor, temporary = tempfile.mkstemp(dir=path.parent, prefix=".credential-")
        try:
            with os.fdopen(descriptor, "w", encoding="utf-8", newline="") as stream:
                stream.write(value)
                stream.flush()
                os.fsync(stream.fileno())
            permissions(temporary, 0o400, uid, gid)
            os.replace(temporary, path)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)
    if not value or any(c in value for c in "\r\n\0"):
        raise ValueError("Stored credential is invalid; refusing to replace it")
    permissions(path, 0o400, uid, gid)
    return value


def initialize(db_path, backend_path, environment=None):
    environment = os.environ if environment is None else environment
    db_path, backend_path = Path(db_path), Path(backend_path)
    db_path.mkdir(parents=True, exist_ok=True)
    backend_path.mkdir(parents=True, exist_ok=True)
    permissions(db_path, 0o700)
    permissions(backend_path, 0o750, 0, 10001)
    with (db_path / ".initialize.lock").open("a+b") as lock:
        if os.name == "posix":
            import fcntl
            fcntl.flock(lock.fileno(), fcntl.LOCK_EX)
        else:
            import msvcrt
            lock.write(b"\0")
            lock.flush()
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_LOCK, 1)
        password = read_or_create(db_path / "db-password", environment.get("INIT_DB_PASSWORD", ""))
        read_or_create(db_path / "root-password", environment.get("INIT_DB_ROOT_PASSWORD", ""))
        backend_password = read_or_create(backend_path / "spring.datasource.password", password, uid=10001, gid=10001)
        if not secrets.compare_digest(password, backend_password):
            raise ValueError("Database and backend credential volumes do not match")
        jwt = read_or_create(backend_path / "jwt.secret", environment.get("INIT_JWT_SECRET", ""), length=64, uid=10001, gid=10001)
        if len(jwt.encode("utf-8")) < 48:
            raise ValueError("Stored JWT secret must be at least 48 bytes")
    print("Credential initialization complete; existing credentials preserved.")


if __name__ == "__main__":
    initialize(os.environ.get("DB_SECRET_DIR", "/db-secrets"), os.environ.get("BACKEND_SECRET_DIR", "/backend-secrets"))
