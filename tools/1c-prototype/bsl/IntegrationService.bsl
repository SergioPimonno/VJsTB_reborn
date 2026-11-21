// Native 1C prototype. All catalogue and availability calculations execute here.
// HTTP/file adapters only transport JSON. Reads never create reservations or seed data.
// Catalog metadata is deliberately small and editable through standard 1C forms.

Function JSONText(Value) Export
    Writer = New JSONWriter;
    Writer.SetString();
    WriteJSON(Writer, Value);
    Return Writer.Close();
EndFunction

Function ParseJSON(Text) Export
    Reader = New JSONReader;
    Reader.SetString(Text);
    Result = ReadJSON(Reader);
    Reader.Close();
    Return Result;
EndFunction

Function Prop(Value, Name, DefaultValue = Undefined)
    If TypeOf(Value) <> Type("Structure") Then
        Return DefaultValue;
    EndIf;
    Result = Undefined;
    If Value.Property(Name, Result) Then
        Return Result;
    EndIf;
    Return DefaultValue;
EndFunction

Function NonemptyString(Value)
    Return TypeOf(Value) = Type("String") And StrLen(TrimAll(Value)) > 0;
EndFunction

Function IsUUID(Value)
    If Not NonemptyString(Value) Or StrLen(Value) <> 36 Then
        Return False;
    EndIf;
    Try
        Parsed = New UUID(Value);
        Return True;
    Except
        Return False;
    EndTry;
EndFunction

Function IsWholeQuantity(Value, AllowZero = True)
    If TypeOf(Value) <> Type("Number") Then
        Return False;
    EndIf;
    Return Value = Int(Value) And Value <= 2147483647
        And ((AllowZero And Value >= 0) Or (Not AllowZero And Value > 0));
EndFunction

Function UTCText(Value)
    Return XMLString(Value) + "Z";
EndFunction

Function ParseUTC(Value)
    If TypeOf(Value) <> Type("String") Or StrLen(Value) <> 20 Then
        Return Undefined;
    EndIf;
    Try
        Parsed = Date(Number(Left(Value, 4)), Number(Mid(Value, 6, 2)),
            Number(Mid(Value, 9, 2)), Number(Mid(Value, 12, 2)),
            Number(Mid(Value, 15, 2)), Number(Mid(Value, 18, 2)));
        If UTCText(Parsed) <> Value Then
            Return Undefined;
        EndIf;
        Return Parsed;
    Except
        Return Undefined;
    EndTry;
EndFunction

Function Envelope(Status, Body)
    Return New Structure("status,body", Status, Body);
EndFunction

Function ErrorResponse(Status, Code, Message, RequestId = Undefined, Details = Undefined)
    If Details = Undefined Then
        Details = New Array;
    EndIf;
    Error = New Structure("code,message", Code, Message);
    Body = New Structure("apiVersion,requestId,error,details", "1.0", RequestId, Error, Details);
    Return Envelope(Status, Body);
EndFunction

Procedure AddDetail(Details, Path, Code, Message)
    Details.Add(New Structure("path,code,message", Path, Code, Message));
EndProcedure

Function BaseId()
    Return Constants.BaseId.Get();
EndFunction

Function ReadEquipment()
    Query = New Query("SELECT E.Ref AS Ref, E.Description AS Name, E.VariantName AS VariantName, E.Active AS Active
        |FROM Catalog.Equipment AS E WHERE NOT E.DeletionMark ORDER BY E.Description, E.VariantName");
    Return Query.Execute().Unload();
EndFunction

Function ReadWarehouses()
    Query = New Query("SELECT W.Ref AS Ref, W.Description AS Name, W.Active AS Active
        |FROM Catalog.Warehouses AS W WHERE NOT W.DeletionMark ORDER BY W.Description");
    Return Query.Execute().Unload();
EndFunction

Function CatalogResponse() Export
    If Not IsUUID(BaseId()) Then
        Return ErrorResponse(503, "DATA_UNAVAILABLE", "Тестовая база не инициализирована.");
    EndIf;
    Items = New Array;
    Warehouses = New Array;
    For Each Row In ReadEquipment() Do
        VariantName = Undefined;
        If NonemptyString(Row.VariantName) Then
            VariantName = Row.VariantName;
        EndIf;
        Items.Add(New Structure("itemId,characteristicId,name,variantName,unit,active",
            String(Row.Ref.UUID()), Undefined, Row.Name, VariantName, "pcs", Row.Active));
    EndDo;
    For Each Row In ReadWarehouses() Do
        Warehouses.Add(New Structure("warehouseId,name,active", String(Row.Ref.UUID()), Row.Name, Row.Active));
    EndDo;
    Body = New Structure("apiVersion,baseId,baseName,snapshotAt,demoData,warehouses,items",
        "1.0", BaseId(), "AVE_TB — демонстрационная тестовая база", UTCText(CurrentUniversalDate()),
        True, Warehouses, Items);
    Return Envelope(200, Body);
EndFunction

Function CheckRequest(Request)
    Details = New Array;
    If TypeOf(Request) <> Type("Structure") Then
        AddDetail(Details, "$", "INVALID_OBJECT", "Ожидается объект JSON.");
        Return Details;
    EndIf;
    If Prop(Request, "apiVersion") <> "1.0" Then
        AddDetail(Details, "apiVersion", "INVALID_VERSION", "Поддерживается версия 1.0.");
    EndIf;
    If Not IsUUID(Prop(Request, "requestId")) Then
        AddDetail(Details, "requestId", "INVALID_UUID", "Нужен UUID запроса.");
    EndIf;
    If Not IsUUID(Prop(Request, "baseId")) Then
        AddDetail(Details, "baseId", "INVALID_UUID", "Нужен UUID базы.");
    EndIf;
    Project = Prop(Request, "project");
    If Not NonemptyString(Prop(Project, "externalId")) Or Not NonemptyString(Prop(Project, "name")) Then
        AddDetail(Details, "project", "INVALID_PROJECT", "Нужны идентификатор и имя проекта.");
    EndIf;
    WarehouseId = Prop(Request, "warehouseId");
    WarehouseFound = False;
    If IsUUID(WarehouseId) Then
        For Each Row In ReadWarehouses() Do
            If String(Row.Ref.UUID()) = Lower(WarehouseId) And Row.Active Then
                WarehouseFound = True;
            EndIf;
        EndDo;
    EndIf;
    If Not WarehouseFound Then
        AddDetail(Details, "warehouseId", "INVALID_WAREHOUSE", "Склад не найден или неактивен.");
    EndIf;
    Period = Prop(Request, "period");
    StartAt = ParseUTC(Prop(Period, "from"));
    EndAt = ParseUTC(Prop(Period, "to"));
    If StartAt = Undefined Or EndAt = Undefined Then
        AddDetail(Details, "period", "INVALID_PERIOD", "Нужны даты UTC в формате YYYY-MM-DDTHH:mm:ssZ.");
    ElsIf StartAt >= EndAt Then
        AddDetail(Details, "period", "INVALID_PERIOD", "Начало должно быть раньше конца.");
    EndIf;
    Lines = Prop(Request, "lines");
    If TypeOf(Lines) <> Type("Array") Then
        AddDetail(Details, "lines", "INVALID_LINES", "Нужен непустой массив позиций.");
        Return Details;
    EndIf;
    If Lines.Count() = 0 Or Lines.Count() > 200 Then
        AddDetail(Details, "lines", "INVALID_LINES", "Допустимо от 1 до 200 позиций.");
    EndIf;
    LineIds = New Map;
    TargetIds = New Map;
    Index = 0;
    For Each Line In Lines Do
        Path = "lines[" + String(Index) + "]";
        Index = Index + 1;
        LineId = Prop(Line, "lineId");
        ItemId = Prop(Line, "itemId");
        CharacteristicId = Prop(Line, "characteristicId");
        If Not NonemptyString(LineId) Then
            AddDetail(Details, Path + ".lineId", "INVALID_LINE_ID", "Нужен идентификатор строки.");
        ElsIf LineIds.Get(LineId) <> Undefined Then
            AddDetail(Details, Path + ".lineId", "DUPLICATE_LINE", "Идентификатор строки повторяется.");
        Else
            LineIds.Insert(LineId, True);
        EndIf;
        If Not IsUUID(ItemId) Then
            AddDetail(Details, Path + ".itemId", "INVALID_UUID", "Нужен UUID номенклатуры.");
        EndIf;
        If CharacteristicId <> Undefined And Not IsUUID(CharacteristicId) Then
            AddDetail(Details, Path + ".characteristicId", "INVALID_UUID", "Характеристика должна быть UUID или null.");
        EndIf;
        If IsUUID(ItemId) Then
            TargetKey = Lower(ItemId) + "/" + Lower(String(CharacteristicId));
            If TargetIds.Get(TargetKey) <> Undefined Then
                AddDetail(Details, Path, "DUPLICATE_TARGET", "Сначала объедините количества одной позиции.");
            Else
                TargetIds.Insert(TargetKey, True);
            EndIf;
        EndIf;
        If Not IsWholeQuantity(Prop(Line, "quantity"), False) Then
            AddDetail(Details, Path + ".quantity", "INVALID_QUANTITY", "Количество должно быть положительным целым числом.");
        EndIf;
        If Prop(Line, "unit") <> "pcs" Then
            AddDetail(Details, Path + ".unit", "INVALID_UNIT", "Прототип поддерживает только штуки (pcs).");
        EndIf;
        SourceIds = Prop(Line, "sourceIds");
        If TypeOf(SourceIds) <> Type("Array") Then
            AddDetail(Details, Path + ".sourceIds", "INVALID_SOURCES", "Нужен список источников потребности.");
        Else
            If SourceIds.Count() = 0 Then
                AddDetail(Details, Path + ".sourceIds", "INVALID_SOURCES", "Список источников пуст.");
            EndIf;
            For Each SourceId In SourceIds Do
                If Not NonemptyString(SourceId) Then
                    AddDetail(Details, Path + ".sourceIds", "INVALID_SOURCES", "Источник должен быть непустой строкой.");
                EndIf;
            EndDo;
        EndIf;
    EndDo;
    Return Details;
EndFunction

Function BlankResult(Line)
    Result = New Structure;
    For Each Name In StrSplit("lineId,itemId,characteristicId,unit,sourceIds", ",") Do
        Result.Insert(Name, Prop(Line, Name));
    EndDo;
    Result.Insert("requested", Line.quantity);
    Result.Insert("itemName", Undefined);
    Result.Insert("variantName", Undefined);
    For Each Name In StrSplit("stockQuantity,unavailableQuantity,peakBusyQuantity,availableQuantity,toPickQuantity,shortageQuantity", ",") Do
        Result.Insert(Name, Undefined);
    EndDo;
    Result.Insert("status", "invalid");
    Result.Insert("errors", New Array);
    Return Result;
EndFunction

Function InvalidLine(Result, Code, Message)
    Result.errors.Add(New Structure("code,message", Code, Message));
    Return Result;
EndFunction

Function EquipmentRow(ItemId, Items)
    For Each Row In Items Do
        If String(Row.Ref.UUID()) = Lower(ItemId) Then
            Return Row;
        EndIf;
    EndDo;
    Return Undefined;
EndFunction

Function PeakBusy(Equipment, Warehouse, StartAt, EndAt)
    Query = New Query("SELECT B.StartAt AS StartAt, B.EndAt AS EndAt, B.Quantity AS Quantity
        |FROM Catalog.Busy AS B WHERE NOT B.DeletionMark AND B.Equipment = &Equipment AND B.Warehouse = &Warehouse");
    Query.SetParameter("Equipment", Equipment);
    Query.SetParameter("Warehouse", Warehouse);
    Rows = Query.Execute().Unload();
    Events = New ValueTable;
    Events.Columns.Add("Moment", New TypeDescription("Date"));
    Events.Columns.Add("Delta", New TypeDescription("Number"));
    For Each Row In Rows Do
        If Not IsWholeQuantity(Row.Quantity, False) Or Row.StartAt >= Row.EndAt Then
            Return Undefined;
        EndIf;
        If Row.StartAt < EndAt And Row.EndAt > StartAt Then
            BeginAt = Max(Row.StartAt, StartAt);
            FinishAt = Min(Row.EndAt, EndAt);
            Event = Events.Add();
            Event.Moment = BeginAt;
            Event.Delta = Row.Quantity;
            Event = Events.Add();
            Event.Moment = FinishAt;
            Event.Delta = -Row.Quantity;
        EndIf;
    EndDo;
    // End events precede starts at the same second: intervals are [from,to).
    Events.Sort("Moment Asc, Delta Asc");
    Current = 0;
    Peak = 0;
    For Each Event In Events Do
        Current = Current + Event.Delta;
        Peak = Max(Peak, Current);
    EndDo;
    Return Peak;
EndFunction

Function CalculateLine(Line, Items, Warehouse, StartAt, EndAt)
    Result = BlankResult(Line);
    Equipment = EquipmentRow(Line.itemId, Items);
    If Equipment = Undefined Then
        Return InvalidLine(Result, "ITEM_NOT_FOUND", "Номенклатура не найдена.");
    EndIf;
    Result.itemName = Equipment.Name;
    If NonemptyString(Equipment.VariantName) Then
        Result.variantName = Equipment.VariantName;
    EndIf;
    If Not Equipment.Active Then
        Return InvalidLine(Result, "ITEM_INACTIVE", "Номенклатура неактивна.");
    EndIf;
    If Prop(Line, "characteristicId") <> Undefined Then
        Return InvalidLine(Result, "CHARACTERISTIC_NOT_FOUND", "В тестовой базе варианты представлены отдельной номенклатурой.");
    EndIf;
    Query = New Query("SELECT S.StockQuantity AS StockQuantity, S.UnavailableQuantity AS UnavailableQuantity
        |FROM Catalog.Stock AS S WHERE NOT S.DeletionMark AND S.Equipment = &Equipment AND S.Warehouse = &Warehouse");
    Query.SetParameter("Equipment", Equipment.Ref);
    Query.SetParameter("Warehouse", Warehouse);
    Stock = Query.Execute().Unload();
    If Stock.Count() = 0 Then
        Return InvalidLine(Result, "STOCK_NOT_DEFINED", "Фонд позиции на складе не задан.");
    EndIf;
    If Stock.Count() <> 1 Then
        Return InvalidLine(Result, "STOCK_DATA_INVALID", "Для позиции найдено несколько записей фонда.");
    EndIf;
    Total = Stock[0].StockQuantity;
    Unavailable = Stock[0].UnavailableQuantity;
    Peak = PeakBusy(Equipment.Ref, Warehouse, StartAt, EndAt);
    If Not IsWholeQuantity(Total) Or Not IsWholeQuantity(Unavailable) Or Peak = Undefined Then
        Return InvalidLine(Result, "STOCK_DATA_INVALID", "Некорректные количества или периоды в складских данных.");
    EndIf;
    Available = Total - Unavailable - Peak;
    If Available < 0 Then
        Return InvalidLine(Result, "STOCK_DATA_INVALID", "Недоступный фонд и занятость превышают общее количество.");
    EndIf;
    Result.stockQuantity = Total;
    Result.unavailableQuantity = Unavailable;
    Result.peakBusyQuantity = Peak;
    Result.availableQuantity = Available;
    Result.toPickQuantity = Min(Line.quantity, Available);
    Result.shortageQuantity = Line.quantity - Result.toPickQuantity;
    Result.status = ?(Result.shortageQuantity > 0, "shortage", "ok");
    Return Result;
EndFunction

Function AvailabilityResponse(Request) Export
    RequestId = Prop(Request, "requestId");
    If Not IsUUID(BaseId()) Then
        Return ErrorResponse(503, "DATA_UNAVAILABLE", "Тестовая база не инициализирована.", RequestId);
    EndIf;
    Details = CheckRequest(Request);
    If Details.Count() > 0 Then
        Return ErrorResponse(422, "INVALID_REQUEST", "Проверьте поля запроса.", RequestId, Details);
    EndIf;
    If Lower(Request.baseId) <> Lower(BaseId()) Then
        Return ErrorResponse(409, "BASE_MISMATCH", "Карта соответствий относится к другой базе.", RequestId);
    EndIf;
    StartAt = ParseUTC(Request.period.from);
    EndAt = ParseUTC(Request.period.to);
    Warehouse = Catalogs.Warehouses.GetRef(New UUID(Request.warehouseId));
    Items = ReadEquipment();
    Results = New Array;
    ResultStatus = "complete";
    For Each Line In Request.lines Do
        Result = CalculateLine(Line, Items, Warehouse, StartAt, EndAt);
        Results.Add(Result);
        If Result.status = "invalid" Then
            ResultStatus = "needs_attention";
        EndIf;
    EndDo;
    Body = New Structure("apiVersion,baseId,requestId,snapshotAt,demoData,resultStatus,project,warehouseId,period,lines",
        "1.0", BaseId(), RequestId, UTCText(CurrentUniversalDate()), True, ResultStatus,
        Request.project, Request.warehouseId, Request.period, Results);
    Return Envelope(200, Body);
EndFunction

Function HandleRequest(Method, Path, BodyText = "") Export
    Try
        If Upper(Method) = "GET" And Path = "/v1/catalog" Then
            Return CatalogResponse();
        ElsIf Upper(Method) = "POST" And Path = "/v1/availability" Then
            Try
                Request = ParseJSON(BodyText);
            Except
                Return ErrorResponse(400, "INVALID_JSON", "Не удалось прочитать JSON запроса.");
            EndTry;
            Return AvailabilityResponse(Request);
        Else
            Return ErrorResponse(404, "NOT_FOUND", "Метод API не найден.");
        EndIf;
    Except
        Return ErrorResponse(503, "DATA_UNAVAILABLE", "Ошибка чтения тестовой базы: " + ErrorDescription());
    EndTry;
EndFunction

Procedure AddEquipment(Id, Name, VariantName)
    Item = Catalogs.Equipment.CreateItem();
    Item.SetNewObjectRef(Catalogs.Equipment.GetRef(New UUID(Id)));
    Item.Description = Name;
    Item.VariantName = VariantName;
    Item.Active = True;
    Item.Write();
EndProcedure

Procedure AddStock(ItemId, Warehouse, Quantity, Unavailable)
    Item = Catalogs.Stock.CreateItem();
    Item.Description = "Демонстрационный фонд";
    Item.Equipment = Catalogs.Equipment.GetRef(New UUID(ItemId));
    Item.Warehouse = Warehouse;
    Item.StockQuantity = Quantity;
    Item.UnavailableQuantity = Unavailable;
    Item.Write();
EndProcedure

Procedure AddBusy(ItemId, Warehouse, StartAt, EndAt, Quantity, ProjectName)
    Item = Catalogs.Busy.CreateItem();
    Item.Description = ProjectName;
    Item.Equipment = Catalogs.Equipment.GetRef(New UUID(ItemId));
    Item.Warehouse = Warehouse;
    Item.StartAt = StartAt;
    Item.EndAt = EndAt;
    Item.Quantity = Quantity;
    Item.ProjectName = ProjectName;
    Item.Write();
EndProcedure

Procedure SeedDemo() Export
    DemoBaseId = "8c7e3620-9f65-4b85-b4c7-13977550c211";
    ExistingId = BaseId();
    If NonemptyString(ExistingId) Then
        If ExistingId <> DemoBaseId Then
            Raise "База уже имеет другой идентификатор. Инициализация отменена.";
        EndIf;
        Return;
    EndIf;
    // Initialisation is explicit and permitted only in a fresh prototype database.
    For Each CatalogName In StrSplit("Equipment,Warehouses,Stock,Busy", ",") Do
        Query = New Query("SELECT TOP 1 T.Ref FROM Catalog." + CatalogName + " AS T");
        If Not Query.Execute().IsEmpty() Then
            Raise "В базе уже есть данные. Инициализация отменена.";
        EndIf;
    EndDo;
    BeginTransaction();
    Try
        WarehouseObject = Catalogs.Warehouses.CreateItem();
        WarehouseObject.SetNewObjectRef(Catalogs.Warehouses.GetRef(New UUID("d79504e5-46f3-40e0-9037-c460bd53a668")));
        WarehouseObject.Description = "Учебный склад";
        WarehouseObject.Active = True;
        WarehouseObject.Write();
        Warehouse = WarehouseObject.Ref;
        AddEquipment("11111111-1111-4111-8111-111111111111", "NovaStar MCTRL4K", "");
        AddEquipment("22222222-2222-4222-8222-222222222222", "Кабель EtherCON — EtherCON", "20 м");
        AddEquipment("33333333-3333-4333-8333-333333333333", "Панель 75 дюймов — учебная модель", "");
        AddEquipment("44444444-4444-4444-8444-444444444444", "Кабель EtherCON — EtherCON", "10 м");
        AddStock("11111111-1111-4111-8111-111111111111", Warehouse, 5, 1);
        AddStock("22222222-2222-4222-8222-222222222222", Warehouse, 40, 2);
        AddStock("33333333-3333-4333-8333-333333333333", Warehouse, 2, 0);
        AddStock("44444444-4444-4444-8444-444444444444", Warehouse, 50, 0);
        StartAt = Date(2026, 12, 1, 6, 0, 0);
        MiddleAt = Date(2026, 12, 2, 6, 0, 0);
        EndAt = Date(2026, 12, 3, 15, 0, 0);
        AddBusy("11111111-1111-4111-8111-111111111111", Warehouse, StartAt, MiddleAt, 1, "Демо: первая смена");
        AddBusy("11111111-1111-4111-8111-111111111111", Warehouse, MiddleAt, EndAt, 1, "Демо: вторая смена");
        AddBusy("22222222-2222-4222-8222-222222222222", Warehouse, StartAt, MiddleAt, 8, "Демо: первая смена");
        AddBusy("22222222-2222-4222-8222-222222222222", Warehouse, MiddleAt, EndAt, 8, "Демо: вторая смена");
        AddBusy("33333333-3333-4333-8333-333333333333", Warehouse, StartAt, EndAt, 1, "Демо: другой проект");
        Constants.BaseId.Set(DemoBaseId);
        CommitTransaction();
    Except
        RollbackTransaction();
        Raise;
    EndTry;
EndProcedure

// Batch adapter. A local launcher supplies a fresh command file inside its own
// prototype work directory. The response is atomically exposed by renaming temp.
Procedure HandleFileCommand(CommandPath) Export
    CommandDocument = New TextDocument;
    CommandDocument.Read(CommandPath, TextEncoding.UTF8);
    Command = ParseJSON(CommandDocument.GetText());
    ResponsePath = Prop(Command, "responsePath");
    If Not NonemptyString(ResponsePath) Then
        Raise "В команде не задан responsePath.";
    EndIf;
    Try
        If Prop(Command, "seed", False) = True Then
            SeedDemo();
        EndIf;
        Method = Prop(Command, "method", "GET");
        Path = Prop(Command, "path", "/v1/catalog");
        Body = Prop(Command, "body");
        BodyText = ?(Body = Undefined, "", JSONText(Body));
        Result = HandleRequest(Method, Path, BodyText);
    Except
        Result = ErrorResponse(503, "DATA_UNAVAILABLE", ErrorDescription());
    EndTry;
    ResponseDocument = New TextDocument;
    ResponseDocument.SetText(JSONText(Result));
    TempPath = ResponsePath + ".tmp";
    ResponseDocument.Write(TempPath, TextEncoding.UTF8);
    MoveFile(TempPath, ResponsePath);
EndProcedure
