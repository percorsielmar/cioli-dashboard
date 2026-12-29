import base64
import getpass
import hashlib
import hmac
import os
import time

import jwt

from .config import DEMO_API_TOKEN, DEMO_PASSWORD, Settings
from .schemas import LoginRequest, TokenResponse

ITERATIONS = 600_000


class AuthError(Exception):
    pass


def hash_password(password: str, iterations: int = ITERATIONS) -> str:
    salt = os.urandom(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, iterations)
    return f"pbkdf2:{iterations}:{base64.b64encode(salt).decode()}:{base64.b64encode(digest).decode()}"


def verify_password(password: str, stored: str) -> bool:
    _, iterations, salt, digest = stored.split(":")
    candidate = hashlib.pbkdf2_hmac(
        "sha256", password.encode(), base64.b64decode(salt), int(iterations)
    )
    return hmac.compare_digest(candidate, base64.b64decode(digest))


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


class AuthService:
    def __init__(self, settings: Settings):
        self.settings = settings
        mock = settings.mode == "mock"
        self.password_hash = settings.auth_password_hash or (
            hash_password(DEMO_PASSWORD, 1000) if mock else ""
        )
        self.token_hash = settings.auth_api_token_hash or (hash_token(DEMO_API_TOKEN) if mock else "")

    def login(self, request: LoginRequest) -> TokenResponse:
        if request.api_token:
            if not self.token_hash or not hmac.compare_digest(
                hash_token(request.api_token), self.token_hash
            ):
                raise AuthError
            return self._issue("api-token")
        password_ok = verify_password(request.password, self.password_hash)
        email_ok = hmac.compare_digest(
            request.email.strip().lower().encode(), self.settings.auth_email.lower().encode()
        )
        if not (password_ok and email_ok):
            raise AuthError
        return self._issue(self.settings.auth_email)

    def refresh(self, token: str) -> TokenResponse:
        return self._issue(self._decode(token, "refresh"))

    def authenticate(self, token: str) -> str:
        return self._decode(token, "access")

    def _decode(self, token: str, kind: str) -> str:
        try:
            claims = jwt.decode(
                token,
                self.settings.jwt_secret,
                algorithms=["HS256"],
                options={"require": ["exp", "sub", "typ"]},
            )
        except jwt.InvalidTokenError as error:
            raise AuthError from error
        if claims["typ"] != kind:
            raise AuthError
        return claims["sub"]

    def _issue(self, subject: str) -> TokenResponse:
        now = int(time.time())

        def encode(kind: str, ttl: int) -> str:
            claims = {"sub": subject, "typ": kind, "iat": now, "exp": now + ttl}
            return jwt.encode(claims, self.settings.jwt_secret, algorithm="HS256")

        return TokenResponse(
            access_token=encode("access", self.settings.access_ttl_seconds),
            refresh_token=encode("refresh", self.settings.refresh_ttl_seconds),
            expires_in=self.settings.access_ttl_seconds,
        )


if __name__ == "__main__":
    print(hash_password(getpass.getpass("Password: ")))
