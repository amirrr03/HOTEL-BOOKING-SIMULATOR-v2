"""Django settings for the legacy simulator and the new LuxeStay API."""

from pathlib import Path
import os
import sys

BASE_DIR = Path(__file__).resolve().parent.parent
# The API app belongs to the backend tree, while this Django project also
# preserves the original root-level simulator entry point.
#menard part
sys.path.insert(0, str(BASE_DIR / "backend" / "django_api"))
SECRET_KEY = os.environ.get(
    "DJANGO_SECRET_KEY", "luxestay-local-development-key-not-for-production"
)
DEBUG = os.environ.get("DJANGO_DEBUG", "false").strip().lower() in {"1", "true", "yes"}
ALLOWED_HOSTS = [
    host.strip()
    for host in os.environ.get(
        "DJANGO_ALLOWED_HOSTS", "https://hotel-bookin-simulator-v2.vercel.app/"
    ).split(",")
    if host.strip()
]
ROOT_URLCONF = "luxestay.urls"
INSTALLED_APPS = [
    "django.contrib.contenttypes",
    "django.contrib.staticfiles",
    "booking",
    "catalog_api",
]
MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "django.contrib.sessions.middleware.SessionMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.middleware.clickjacking.XFrameOptionsMiddleware",
]
SECURE_CONTENT_TYPE_NOSNIFF = True
X_FRAME_OPTIONS = "DENY"
TEMPLATES = [
    {
        "BACKEND": "django.template.backends.django.DjangoTemplates",
        "DIRS": [BASE_DIR / "templates"],
        "APP_DIRS": True,
        "OPTIONS": {
            "context_processors": [
                "django.template.context_processors.request",
                "django.contrib.messages.context_processors.messages",
            ]
        },
    }
]
WSGI_APPLICATION = "luxestay.wsgi.application"
ASGI_APPLICATION = "luxestay.asgi.application"
# Keep the original simulator database-free by default. The Docker API service
# supplies DB_* values and uses PostgreSQL for the shared booking schema.
if os.environ.get("DB_HOST"):
    DATABASES = {
        "default": {
            "ENGINE": "django.db.backends.postgresql",
            "NAME": os.environ.get("DB_NAME", "luxestay"),
            "USER": os.environ.get("DB_USER", "luxestay"),
            "PASSWORD": os.environ.get("DB_PASSWORD", ""),
            "HOST": os.environ["DB_HOST"],
            "PORT": os.environ.get("DB_PORT", "5432"),
            "CONN_MAX_AGE": 60,
        }
    }
# Signed cookies keep the original simulator independent of a database.
SESSION_ENGINE = "django.contrib.sessions.backends.signed_cookies"
SESSION_COOKIE_HTTPONLY = True
SESSION_COOKIE_SAMESITE = "Lax"
LANGUAGE_CODE = "en"
TIME_ZONE = "Asia/Manila"
USE_I18N = True
USE_TZ = True
DEFAULT_COUNTRY = "PH"
DEFAULT_CURRENCY = "PHP"
DATE_FORMAT = "d M Y"
SHORT_DATE_FORMAT = "d M Y"
STATIC_URL = "static/"
STATICFILES_DIRS = [BASE_DIR / "static"]
DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"
