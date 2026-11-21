"""Generate standalone 1C Designer XML sources for the AVE_TB prototype.

This writes source files only. A real 1C Designer /LoadConfigFromFiles and
/CheckConfig must succeed before these sources are described as compiled.
No corporate database or pre-existing .1CD is read or modified here.

The XML element layout was checked against original Designer exports:
https://github.com/fokusov/MyMoney/blob/master/Configuration.xml
https://github.com/fokusov/MyMoney/blob/master/Catalogs/Контакты.xml
https://github.com/fokusov/MyMoney/blob/master/Constants/ОсновнаяВалютаУчета.xml
https://github.com/electr0z/webhook_1c_for_telegram/blob/master/HTTPServices/HookUp.xml
Current generated type contracts were checked against these Designer exports:
https://github.com/1Ci-Company/Jet/blob/80884def67e2a75185452a6a13ff394075e457e0/cf/Constants/UseNotes.xml
https://github.com/1Ci-Company/Jet/blob/80884def67e2a75185452a6a13ff394075e457e0/cf/Catalogs/Users.xml
Only platform schema/enum conventions are reused, not application code or data.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import uuid
import xml.etree.ElementTree as ET
from xml.sax.saxutils import escape, quoteattr


HERE = Path(__file__).resolve().parent
NS = {
    "": "http://v8.1c.ru/8.3/MDClasses",
    "app": "http://v8.1c.ru/8.2/managed-application/core",
    "cfg": "http://v8.1c.ru/8.1/data/enterprise/current-config",
    "v8": "http://v8.1c.ru/8.1/data/core",
    "xr": "http://v8.1c.ru/8.3/xcf/readable",
    "xs": "http://www.w3.org/2001/XMLSchema",
    "xsi": "http://www.w3.org/2001/XMLSchema-instance",
}


def uid(key: str) -> str:
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "https://ave-tb.local/prototype-1c/" + key))


def element(name: str, value: object = "") -> str:
    return f"<{name}>{escape(str(value))}</{name}>" if value != "" else f"<{name}/>"


def properties(values: dict[str, object]) -> str:
    return "".join(element(key, value) for key, value in values.items())


def named(name: str, caption: str) -> str:
    return (element("Name", name) + "<Synonym><v8:item><v8:lang>ru</v8:lang>"
            + element("v8:content", caption) + "</v8:item></Synonym><Comment/>")


def metadata(kind: str, key: str, content: str) -> str:
    xmlns = " ".join(("xmlns" + (":" + prefix if prefix else "")) + "=" + quoteattr(uri)
                     for prefix, uri in NS.items())
    return (f'<?xml version="1.0" encoding="UTF-8"?>\n<MetaDataObject {xmlns} version="2.9">'
            f'<{kind} uuid="{uid(key)}">{content}</{kind}></MetaDataObject>\n')


def generated_types(kind: str, name: str, categories: list[str]) -> str:
    return "<InternalInfo>" + "".join(
        f'<xr:GeneratedType name="{kind}{cat}.{name}" category="{cat}">'
        + element("xr:TypeId", uid(f"{kind}/{name}/{cat}/type"))
        + element("xr:ValueId", uid(f"{kind}/{name}/{cat}/value"))
        + "</xr:GeneratedType>" for cat in categories) + "</InternalInfo>"


def type_xml(type_name: str, length: int = 0) -> str:
    value = element("v8:Type", type_name)
    if type_name == "xs:string":
        value += "<v8:StringQualifiers>" + properties({"v8:Length": length, "v8:AllowedLength": "Variable"}) + "</v8:StringQualifiers>"
    elif type_name == "xs:decimal":
        value += "<v8:NumberQualifiers>" + properties({"v8:Digits": 10, "v8:FractionDigits": 0, "v8:AllowedSign": "Any"}) + "</v8:NumberQualifiers>"
    elif type_name == "xs:dateTime":
        value += "<v8:DateQualifiers><v8:DateFractions>DateTime</v8:DateFractions></v8:DateQualifiers>"
    return "<Type>" + value + "</Type>"


def field_properties() -> str:
    return (properties({"PasswordMode": "false", "Format": "", "EditFormat": "", "ToolTip": "",
                        "MarkNegatives": "false", "Mask": "", "MultiLine": "false", "ExtendedEdit": "false"})
            + '<MinValue xsi:nil="true"/><MaxValue xsi:nil="true"/>'
            + properties({"FillFromFillingValue": "false"}) + '<FillValue xsi:nil="true"/>'
            + properties({"FillChecking": "DontCheck", "ChoiceFoldersAndItems": "Items", "ChoiceParameterLinks": "",
                          "ChoiceParameters": "", "QuickChoice": "Auto", "CreateOnInput": "Auto", "ChoiceForm": "",
                          "LinkByType": "", "ChoiceHistoryOnInput": "Auto"}))


def attribute(catalog: str, name: str, caption: str, type_name: str, length: int = 0) -> str:
    return (f'<Attribute uuid="{uid("Catalog/" + catalog + "/Attribute/" + name)}"><Properties>'
            + named(name, caption) + type_xml(type_name, length) + field_properties()
            + properties({"Use": "ForItem", "Indexing": "DontIndex", "FullTextSearch": "DontUse"})
            + "</Properties></Attribute>")


CATALOGS = {
    "Equipment": ("Оборудование", [
        ("VariantName", "Вариант", "xs:string", 100), ("Active", "Активно", "xs:boolean", 0)]),
    "Warehouses": ("Склады", [("Active", "Активен", "xs:boolean", 0)]),
    "Stock": ("Складской фонд", [
        ("Equipment", "Оборудование", "cfg:CatalogRef.Equipment", 0),
        ("Warehouse", "Склад", "cfg:CatalogRef.Warehouses", 0),
        ("StockQuantity", "Всего, шт.", "xs:decimal", 0),
        ("UnavailableQuantity", "Неисправно / недоступно, шт.", "xs:decimal", 0)]),
    "Busy": ("Тестовая занятость", [
        ("Equipment", "Оборудование", "cfg:CatalogRef.Equipment", 0),
        ("Warehouse", "Склад", "cfg:CatalogRef.Warehouses", 0),
        ("StartAt", "Начало UTC", "xs:dateTime", 0), ("EndAt", "Конец UTC", "xs:dateTime", 0),
        ("Quantity", "Количество, шт.", "xs:decimal", 0), ("ProjectName", "Тестовый проект", "xs:string", 120)]),
}


def catalog_xml(name: str, caption: str, fields: list[tuple]) -> str:
    body = generated_types("Catalog", name, ["Object", "Ref", "Selection", "List", "Manager"])
    body += "<Properties>" + named(name, caption)
    body += properties({
        "Hierarchical": "false", "HierarchyType": "HierarchyFoldersAndItems", "LimitLevelCount": "false",
        "LevelCount": 2, "FoldersOnTop": "true", "UseStandardCommands": "true", "Owners": "",
        "SubordinationUse": "ToItems", "CodeLength": 9, "DescriptionLength": 150, "CodeType": "String",
        "CodeAllowedLength": "Variable", "CodeSeries": "WholeCatalog", "CheckUnique": "true",
        "Autonumbering": "true", "DefaultPresentation": "AsDescription", "Characteristics": "",
        "PredefinedDataUpdate": "Auto", "EditType": "InDialog", "QuickChoice": "false", "ChoiceMode": "BothWays"})
    body += "<InputByString>" + element("xr:Field", f"Catalog.{name}.StandardAttribute.Description") + "</InputByString>"
    body += properties({
        "SearchStringModeOnInputByString": "Begin", "FullTextSearchOnInputByString": "DontUse",
        "ChoiceDataGetModeOnInputByString": "Directly", "DefaultObjectForm": "", "DefaultFolderForm": "",
        "DefaultListForm": "", "DefaultChoiceForm": "", "DefaultFolderChoiceForm": "", "AuxiliaryObjectForm": "",
        "AuxiliaryFolderForm": "", "AuxiliaryListForm": "", "AuxiliaryChoiceForm": "", "AuxiliaryFolderChoiceForm": "",
        "IncludeHelpInContents": "false", "BasedOn": "", "DataLockFields": "", "DataLockControlMode": "Automatic",
        "FullTextSearch": "DontUse", "ObjectPresentation": "", "ExtendedObjectPresentation": "", "ListPresentation": "",
        "ExtendedListPresentation": "", "Explanation": "", "CreateOnInput": "Use", "ChoiceHistoryOnInput": "Auto"})
    body += "</Properties><ChildObjects>" + "".join(attribute(name, *field) for field in fields) + "</ChildObjects>"
    return metadata("Catalog", "Catalog/" + name, body)


def configuration_xml() -> str:
    # These six values identify built-in platform objects, not objects from another application.
    classes = ["9cd510cd-abfc-11d4-9434-004095e12fc7", "9fcd25a0-4822-11d4-9414-008048da11f9",
               "e3687481-0a87-462c-a166-9f34594f9bba", "9de14907-ec23-4a07-96f0-85521cb6b53b",
               "51f2d5d8-ea4d-4064-8892-82951750031e", "e68182ea-4237-4383-967f-90c1e3370bc7"]
    body = "<InternalInfo>" + "".join("<xr:ContainedObject>" + element("xr:ClassId", cls)
            + element("xr:ObjectId", uid("Configuration/contained/" + cls)) + "</xr:ContainedObject>" for cls in classes) + "</InternalInfo>"
    body += "<Properties>" + named("AVEPrototype", "AVE_TB — тестовая база оборудования")
    body += properties({"NamePrefix": "", "ConfigurationExtensionCompatibilityMode": "Version8_3_16",
                        "DefaultRunMode": "ManagedApplication"})
    body += '<UsePurposes><v8:Value xsi:type="app:ApplicationUsePurpose">PlatformApplication</v8:Value></UsePurposes>'
    body += properties({
        "ScriptVariant": "English", "DefaultRoles": "", "Vendor": "AVE_TB", "Version": "0.1.0",
        "UpdateCatalogAddress": "", "IncludeHelpInContents": "false", "UseManagedFormInOrdinaryApplication": "false",
        "UseOrdinaryFormInManagedApplication": "false", "AdditionalFullTextSearchDictionaries": "",
        "CommonSettingsStorage": "", "ReportsUserSettingsStorage": "", "ReportsVariantsStorage": "",
        "FormDataSettingsStorage": "", "DynamicListsUserSettingsStorage": "", "Content": "", "DefaultReportForm": "",
        "DefaultReportVariantForm": "", "DefaultReportSettingsForm": "", "DefaultDynamicListSettingsForm": "",
        "DefaultSearchForm": "", "RequiredMobileApplicationPermissions": "", "StandaloneConfigurationRestrictionRoles": "",
        "MainClientApplicationWindowMode": "Normal", "DefaultInterface": "", "DefaultStyle": "", "DefaultLanguage": "Language.Russian",
        "BriefInformation": "", "DetailedInformation": "", "Copyright": "", "VendorInformationAddress": "",
        "ConfigurationInformationAddress": "", "DataLockControlMode": "Automatic", "ObjectAutonumerationMode": "AutoFree",
        "ModalityUseMode": "DontUse", "SynchronousPlatformExtensionAndAddInCallUseMode": "Use",
        "InterfaceCompatibilityMode": "Taxi", "CompatibilityMode": "Version8_3_16", "DefaultConstantsForm": ""})
    body += "</Properties><ChildObjects><Language>Russian</Language><CommonModule>IntegrationService</CommonModule>"
    body += "<HTTPService>AVEIntegration</HTTPService><Constant>BaseId</Constant>"
    body += "".join(element("Catalog", name) for name in CATALOGS) + "</ChildObjects>"
    return metadata("Configuration", "Configuration", body)


def constant_xml() -> str:
    # Modern Designer also requires ValueKey. The older XML 2.4 reference
    # omitted it, which made /LoadConfigFromFiles reject this Constant.
    body = generated_types("Constant", "BaseId", ["Manager", "ValueManager", "ValueKey"])
    body += "<Properties>" + named("BaseId", "Идентификатор тестовой базы") + type_xml("xs:string", 36)
    body += properties({"UseStandardCommands": "true", "DefaultForm": "", "ExtendedPresentation": "", "Explanation": ""})
    body += field_properties().replace("<FillFromFillingValue>false</FillFromFillingValue>", "").replace('<FillValue xsi:nil="true"/>', "").replace("<CreateOnInput>Auto</CreateOnInput>", "")
    body += "<DataLockControlMode>Automatic</DataLockControlMode></Properties>"
    return metadata("Constant", "Constant/BaseId", body)


def common_module_xml() -> str:
    body = "<Properties>" + named("IntegrationService", "Сверка оборудования")
    body += properties({"Global": "false", "ClientManagedApplication": "false", "Server": "true",
                        "ExternalConnection": "false", "ClientOrdinaryApplication": "false", "ServerCall": "true",
                        "Privileged": "false", "ReturnValuesReuse": "DontUse"}) + "</Properties>"
    return metadata("CommonModule", "CommonModule/IntegrationService", body)


def http_service_xml() -> str:
    body = "<Properties>" + named("AVEIntegration", "Обмен AVE_TB")
    body += properties({"RootURL": "ave", "ReuseSessions": "DontUse", "SessionMaxAge": 20}) + "</Properties><ChildObjects>"
    for name, method, path in [("Catalog", "GET", "/v1/catalog"), ("Availability", "POST", "/v1/availability")]:
        body += f'<URLTemplate uuid="{uid("http/template/" + name)}"><Properties>' + named(name, name)
        body += element("Template", path) + "</Properties><ChildObjects>"
        body += f'<Method uuid="{uid("http/method/" + name)}"><Properties>' + named(method, method)
        body += properties({"HTTPMethod": method, "Handler": name + method}) + "</Properties></Method></ChildObjects></URLTemplate>"
    return metadata("HTTPService", "HTTPService/AVEIntegration", body + "</ChildObjects>")


MANAGED_APPLICATION = '''// Command mode is explicitly requested by the local prototype launcher.
Procedure OnStart()
    Prefix = "ave_tb-command=";
    If Left(LaunchParameter, StrLen(Prefix)) = Prefix Then
        IntegrationService.HandleFileCommand(Mid(LaunchParameter, StrLen(Prefix) + 1));
        // Terminate is unconditional; False explicitly disables restarting.
        Terminate(False);
    EndIf;
EndProcedure
'''

HTTP_MODULE = '''Function CatalogGET(Request)
    Return MakeResponse(IntegrationService.HandleRequest("GET", "/v1/catalog"));
EndFunction

Function AvailabilityPOST(Request)
    Return MakeResponse(IntegrationService.HandleRequest("POST", "/v1/availability", Request.GetBodyAsString()));
EndFunction

Function MakeResponse(Result)
    Response = New HTTPServiceResponse(Result.status);
    Response.Headers.Insert("Content-Type", "application/json; charset=utf-8");
    Response.Headers.Insert("Cache-Control", "no-store");
    Response.SetBodyFromString(IntegrationService.JSONText(Result.body), TextEncoding.UTF8);
    Return Response;
EndFunction
'''


def generate(output: Path) -> list[Path]:
    output = output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    # A source-only directory marker prevents accidental overwrites of an unrelated tree.
    marker = output / ".ave-prototype-source"
    if any(output.iterdir()) and not marker.exists():
        raise ValueError(f"Refusing to overwrite unmarked non-empty directory: {output}")
    marker.write_text("AVE_TB 1C prototype generated sources\n", encoding="utf-8")
    sources = {
        "Configuration.xml": configuration_xml(),
        "Languages/Russian.xml": metadata("Language", "Language/Russian", "<Properties>" + named("Russian", "Русский") + "<LanguageCode>ru</LanguageCode></Properties>"),
        "Constants/BaseId.xml": constant_xml(),
        "CommonModules/IntegrationService.xml": common_module_xml(),
        "HTTPServices/AVEIntegration.xml": http_service_xml(),
        "Ext/ManagedApplicationModule.bsl": MANAGED_APPLICATION,
        "HTTPServices/AVEIntegration/Ext/Module.bsl": HTTP_MODULE,
        "CommonModules/IntegrationService/Ext/Module.bsl": (HERE / "bsl/IntegrationService.bsl").read_text(encoding="utf-8-sig"),
    }
    for name, (caption, fields) in CATALOGS.items():
        sources[f"Catalogs/{name}.xml"] = catalog_xml(name, caption, fields)
    written = []
    for relative, text in sources.items():
        target = output / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        if target.suffix == ".xml":
            ET.fromstring(text)
        target.write_text(text, encoding="utf-8-sig")
        written.append(target)
    return written


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    files = generate(args.output)
    print(f"Generated {len(files)} source files in {args.output.resolve()}")
    print("XML well-formedness checked. Compilation in 1C Designer is still required.")


if __name__ == "__main__":
    main()
