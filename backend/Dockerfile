FROM python:3.12-slim
WORKDIR /srv
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY cioli_api cioli_api
COPY config config
RUN useradd --system --no-create-home api
USER api
EXPOSE 8080
CMD ["uvicorn", "cioli_api.main:create_app", "--factory", "--host", "0.0.0.0", "--port", "8080"]
