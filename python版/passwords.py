import base64, hashlib, hmac, os


# 负责人 孔国涛。按最新分工标注。
def password_hash(password, salt=None):
    salt = salt or os.urandom(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 600000, 32)
    return "pbkdf2-sha256$600000$" + "$".join(base64.b64encode(v).decode() for v in (salt, digest))


# 负责人 孔国涛。按最新分工标注。
def matches(password, encoded):
    try:
        algorithm, rounds, text, _ = encoded.split("$")
        salt = base64.b64decode(text, validate=True)
        return (
            algorithm == "pbkdf2-sha256"
            and rounds == "600000"
            and len(salt) == 16
            and hmac.compare_digest(password_hash(password, salt), encoded)
        )
    except (ValueError, TypeError):
        return False
