/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns the path of a module into the name a 1C developer uses: {@code src/Catalogs/Goods/Forms/Item/Module.bsl}
 * becomes "Catalog Goods, form Item". A path of an unknown structure stays as it is.
 */
public final class ModuleNames
{
    private static final String SOURCE_FOLDER = "src"; //$NON-NLS-1$

    private static final String CONFIGURATION_FOLDER = "Configuration"; //$NON-NLS-1$

    private static final String MODULE = "Module.bsl"; //$NON-NLS-1$

    private static final String COMMAND_MODULE = "CommandModule.bsl"; //$NON-NLS-1$

    private final Map<String, String> objects = new HashMap<>();

    private final Map<String, String> parts = new HashMap<>();

    private final Map<String, String> modules = new HashMap<>();

    private final Map<String, String> configurationModules = new HashMap<>();

    /** Reads the names in the language of the user interface. */
    public ModuleNames()
    {
        fillObjects();
        fillRegisters();
        fillServices();
        parts.put("Forms", IssuesMessages.Part_Form); //$NON-NLS-1$
        parts.put("Commands", IssuesMessages.Part_Command); //$NON-NLS-1$
        parts.put("Recalculations", IssuesMessages.Part_Recalculation); //$NON-NLS-1$
        parts.put("Tables", IssuesMessages.Part_Table); //$NON-NLS-1$
        parts.put("Cubes", IssuesMessages.Part_Cube); //$NON-NLS-1$
        parts.put("DimensionTables", IssuesMessages.Part_DimensionTable); //$NON-NLS-1$
        parts.put("Functions", IssuesMessages.Part_Function); //$NON-NLS-1$
        modules.put("ObjectModule.bsl", IssuesMessages.Part_ObjectModule); //$NON-NLS-1$
        modules.put("ManagerModule.bsl", IssuesMessages.Part_ManagerModule); //$NON-NLS-1$
        modules.put("RecordSetModule.bsl", IssuesMessages.Part_RecordSetModule); //$NON-NLS-1$
        modules.put("ValueManagerModule.bsl", IssuesMessages.Part_ValueManagerModule); //$NON-NLS-1$
        configurationModules.put("ManagedApplicationModule.bsl", //$NON-NLS-1$
            IssuesMessages.Root_ManagedApplication);
        configurationModules.put("OrdinaryApplicationModule.bsl", //$NON-NLS-1$
            IssuesMessages.Root_OrdinaryApplication);
        configurationModules.put("SessionModule.bsl", IssuesMessages.Root_Session); //$NON-NLS-1$
        configurationModules.put("ExternalConnectionModule.bsl", //$NON-NLS-1$
            IssuesMessages.Root_ExternalConnection);
    }

    private void fillObjects()
    {
        objects.put("CommonModules", IssuesMessages.Kind_CommonModule); //$NON-NLS-1$
        objects.put("CommonForms", IssuesMessages.Kind_CommonForm); //$NON-NLS-1$
        objects.put("CommonCommands", IssuesMessages.Kind_CommonCommand); //$NON-NLS-1$
        objects.put("Constants", IssuesMessages.Kind_Constant); //$NON-NLS-1$
        objects.put("Catalogs", IssuesMessages.Kind_Catalog); //$NON-NLS-1$
        objects.put("Documents", IssuesMessages.Kind_Document); //$NON-NLS-1$
        objects.put("DocumentJournals", IssuesMessages.Kind_DocumentJournal); //$NON-NLS-1$
        objects.put("Enums", IssuesMessages.Kind_Enum); //$NON-NLS-1$
        objects.put("Reports", IssuesMessages.Kind_Report); //$NON-NLS-1$
        objects.put("DataProcessors", IssuesMessages.Kind_DataProcessor); //$NON-NLS-1$
        objects.put("ExternalReports", IssuesMessages.Kind_ExternalReport); //$NON-NLS-1$
        objects.put("ExternalDataProcessors", IssuesMessages.Kind_ExternalDataProcessor); //$NON-NLS-1$
        objects.put("ChartsOfCharacteristicTypes", //$NON-NLS-1$
            IssuesMessages.Kind_ChartOfCharacteristicTypes);
        objects.put("ChartsOfAccounts", IssuesMessages.Kind_ChartOfAccounts); //$NON-NLS-1$
        objects.put("ChartsOfCalculationTypes", IssuesMessages.Kind_ChartOfCalculationTypes); //$NON-NLS-1$
        objects.put("BusinessProcesses", IssuesMessages.Kind_BusinessProcess); //$NON-NLS-1$
        objects.put("Tasks", IssuesMessages.Kind_Task); //$NON-NLS-1$
        objects.put("ExchangePlans", IssuesMessages.Kind_ExchangePlan); //$NON-NLS-1$
        objects.put("FilterCriteria", IssuesMessages.Kind_FilterCriterion); //$NON-NLS-1$
        objects.put("SettingsStorages", IssuesMessages.Kind_SettingsStorage); //$NON-NLS-1$
    }

    private void fillRegisters()
    {
        objects.put("InformationRegisters", IssuesMessages.Kind_InformationRegister); //$NON-NLS-1$
        objects.put("AccumulationRegisters", IssuesMessages.Kind_AccumulationRegister); //$NON-NLS-1$
        objects.put("AccountingRegisters", IssuesMessages.Kind_AccountingRegister); //$NON-NLS-1$
        objects.put("CalculationRegisters", IssuesMessages.Kind_CalculationRegister); //$NON-NLS-1$
        objects.put("Sequences", IssuesMessages.Kind_Sequence); //$NON-NLS-1$
    }

    private void fillServices()
    {
        objects.put("HTTPServices", IssuesMessages.Kind_HttpService); //$NON-NLS-1$
        objects.put("WebServices", IssuesMessages.Kind_WebService); //$NON-NLS-1$
        objects.put("IntegrationServices", IssuesMessages.Kind_IntegrationService); //$NON-NLS-1$
        objects.put("WebSocketClients", IssuesMessages.Kind_WebSocketClient); //$NON-NLS-1$
        objects.put("Bots", IssuesMessages.Kind_Bot); //$NON-NLS-1$
        objects.put("ExternalDataSources", IssuesMessages.Kind_ExternalDataSource); //$NON-NLS-1$
    }

    /**
     * @param path the path of the module, not {@code null}
     * @return the name for the user, the path itself when its structure is not known, never {@code null}
     */
    public String of(String path)
    {
        List<String> segments = List.of(path.split("/")); //$NON-NLS-1$
        int source = segments.indexOf(SOURCE_FOLDER);
        String name = source < 0 ? null : describe(segments.subList(source + 1, segments.size()));
        return name != null ? name : path;
    }

    /** Reads {@code kind/name(/partKind/partName)*(/Ext)?/file}, {@code null} when it is something else. */
    private String describe(List<String> segments)
    {
        if (segments.size() == 2 && CONFIGURATION_FOLDER.equals(segments.get(0)))
        {
            return configurationModules.get(segments.get(1));
        }
        String kind = segments.size() >= 3 ? objects.get(segments.get(0)) : null;
        if (kind == null || segments.size() % 2 == 0)
        {
            return null;
        }
        List<String> names = new ArrayList<>();
        names.add(IssuesMessages.format(kind, segments.get(1)));
        for (int i = 2; i < segments.size() - 1; i += 2)
        {
            String part = parts.get(segments.get(i));
            if (part == null)
            {
                return null;
            }
            names.add(IssuesMessages.format(part, segments.get(i + 1)));
        }
        String file = segments.getLast();
        if (!MODULE.equals(file) && !COMMAND_MODULE.equals(file))
        {
            String module = modules.get(file);
            if (module == null)
            {
                return null;
            }
            names.add(module);
        }
        return String.join(", ", names); //$NON-NLS-1$
    }
}
