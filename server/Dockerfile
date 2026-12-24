FROM python:3.14-slim
WORKDIR /app
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
RUN pip install --no-cache-dir gunicorn==27.0.1
COPY shop_sync.py test_shop_sync.py merch.py test_merch.py team.py test_team.py backup.py pay.html pay.js ./
COPY helper/ ./helper/
COPY owner/ ./owner/
COPY admin.py support.py test_admin.py ./
COPY console/ ./console/
USER 10001:10001
RUN python -m unittest -q
CMD ["gunicorn", "--bind", "0.0.0.0:8000", "--workers", "2", "--umask", "63", "--timeout", "30", "--limit-request-line", "2048", "merch:create_app()"]
