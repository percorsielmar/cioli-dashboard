from datetime import date, datetime
from typing import Annotated
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, FastAPI, HTTPException, Query, Request
from fastapi.responses import JSONResponse
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from .analytics import AnalyticsService
from .auth import AuthError, AuthService
from .config import PlantConfig, Settings, load_plants
from .incentives import load_incentives
from .mock_incentives import mock_incentives
from .schemas import (
    AnomalyFilter,
    AnomalyList,
    ErrorResponse,
    Granularity,
    LoginRequest,
    Plant,
    Reconciliation,
    RefreshRequest,
    Section,
    Summary,
    TokenResponse,
)
from .sources import LiveSource, MockSource, UpstreamError

PREFIX = "/api/v1/cioli1917"
MAX_RANGE_DAYS = 366 * 10
ROME = ZoneInfo("Europe/Rome")


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings.from_env()

    def today() -> date:
        return settings.today or datetime.now(ROME).date()

    plants = load_plants(settings.plants_file)
    if settings.mode == "mock":
        source = MockSource(today)
        incentives = mock_incentives(source, plants["cioli1917"], today())
    else:
        source = LiveSource(settings.upstream_url, settings.upstream_timeout_seconds, today)
        incentives = load_incentives(settings.incentives_file)
    auth = AuthService(settings)
    analytics = AnalyticsService(settings, source, incentives, today)
    bearer = HTTPBearer(auto_error=False)

    app = FastAPI(
        title="Cioli1917 Solar API",
        version="1.0.0",
        docs_url=f"{PREFIX}/docs" if settings.mode == "mock" else None,
        redoc_url=None,
        openapi_url=f"{PREFIX}/openapi.json" if settings.mode == "mock" else None,
    )

    @app.exception_handler(AuthError)
    def auth_error(_: Request, __: AuthError):
        return JSONResponse(
            {"detail": "Credenziali o token non validi"},
            status_code=401,
            headers={"WWW-Authenticate": "Bearer"},
        )

    @app.exception_handler(UpstreamError)
    def upstream_error(_: Request, error: UpstreamError):
        return JSONResponse({"detail": str(error)}, status_code=502)

    def require_user(
        credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer)],
    ) -> str:
        if credentials is None:
            raise AuthError
        return auth.authenticate(credentials.credentials)

    def get_plant(plant_id: str) -> PlantConfig:
        plant = plants.get(plant_id)
        if plant is None:
            raise HTTPException(404, "Impianto non trovato")
        return plant

    PlantDep = Annotated[PlantConfig, Depends(get_plant)]
    unauthorized = {401: {"model": ErrorResponse}}
    data_errors = {**unauthorized, 404: {"model": ErrorResponse}, 502: {"model": ErrorResponse}}

    public = APIRouter(prefix=PREFIX)
    private = APIRouter(prefix=PREFIX, dependencies=[Depends(require_user)])

    @public.get("/health", operation_id="health")
    def health() -> dict[str, str]:
        return {"status": "ok", "mode": settings.mode}

    @public.post("/auth/login", operation_id="login", responses=unauthorized)
    def login(request: LoginRequest) -> TokenResponse:
        return auth.login(request)

    @public.post("/auth/refresh", operation_id="refresh", responses=unauthorized)
    def refresh(request: RefreshRequest) -> TokenResponse:
        return auth.refresh(request.refresh_token)

    @private.get("/plants", operation_id="listPlants", responses=unauthorized)
    def list_plants() -> list[Plant]:
        return [
            Plant(
                id=p.id,
                name=p.name,
                capacity_kwp=p.capacity_kwp,
                sections=[
                    Section(id=s.id, name=s.name, capacity_kwp=s.capacity_kwp) for s in p.sections
                ],
            )
            for p in plants.values()
        ]

    @private.get("/plants/{plant_id}/summary", operation_id="getSummary", responses=data_errors)
    def summary(
        plant: PlantDep,
        from_: Annotated[date, Query(alias="from")],
        to: date,
        granularity: Granularity = Granularity.day,
        section: str | None = None,
    ) -> Summary:
        to = min(to, today())
        if from_ > to:
            raise HTTPException(422, "L'intervallo deve iniziare entro oggi e prima della fine")
        if (to - from_).days > MAX_RANGE_DAYS:
            raise HTTPException(422, "Intervallo troppo lungo")
        if section and plant.section(section) is None:
            raise HTTPException(404, "Sezione non trovata")
        return analytics.summary(plant, section, from_, to, granularity)

    @private.get(
        "/plants/{plant_id}/reconciliation", operation_id="getReconciliation", responses=data_errors
    )
    def reconciliation(
        plant: PlantDep, year: Annotated[int, Query(ge=2000, le=2100)]
    ) -> Reconciliation:
        return analytics.reconciliation(plant, year)

    @private.get("/plants/{plant_id}/anomalies", operation_id="getAnomalies", responses=data_errors)
    def anomalies(plant: PlantDep, status: AnomalyFilter = AnomalyFilter.all) -> AnomalyList:
        return analytics.anomalies(plant, status)

    app.include_router(public)
    app.include_router(private)
    return app
