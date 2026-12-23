/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.text.MessageFormat;

import org.eclipse.osgi.util.NLS;

/** Localized texts of the issues view. */
public final class IssuesMessages extends NLS
{
    private static final String BUNDLE_NAME = "ru.jimmo.edt.sonarq.ui.issues.issues"; //$NON-NLS-1$

    public static String Action_Cancel;
    public static String Action_CheckProject;
    public static String Action_Choose;
    public static String Action_ChooseOther;
    public static String Action_ClearFilter;
    public static String Action_Connect;
    public static String Action_Details;
    public static String Action_EnableLive;
    public static String Action_Hide;
    public static String Action_Load;
    public static String Action_OpenFile;
    public static String Action_OpenLine;
    public static String Action_Refresh;
    public static String Action_Retry;
    public static String Action_Rule;
    public static String Action_Settings;
    public static String Action_ShowWhole;
    public static String Action_Suppress;
    public static String Action_WithoutServer;
    public static String Action_Yes;
    public static String Banner_CheckFailed;
    public static String Banner_ChooseRequest;
    public static String Banner_ChooseRequest_Text;
    public static String Banner_Denied;
    public static String Banner_Denied_Text;
    public static String Banner_Failed;
    public static String Banner_LiveFailed;
    public static String Banner_LiveIssuesOnly;
    public static String Banner_LiveOnly;
    public static String Banner_Missing;
    public static String Banner_NotAnalysed;
    public static String Banner_NotBound;
    public static String Banner_NotConnected;
    public static String Banner_OtherProject;
    public static String Banner_ServerOnly;
    public static String Banner_ShownFrom;
    public static String Banner_Unreachable;
    public static String Binding_NotFound;
    public static String Binding_Several;
    public static String Copy_Line;
    public static String Copy_Rule;
    public static String Copy_Title;
    public static String Details_Back;
    public static String Details_Empty;
    public static String Details_NoDescription;
    public static String Details_Show;
    public static String Fact_Check;
    public static String Fact_Hotspot;
    public static String Fact_InMergeRequest;
    public static String Fact_Line;
    public static String Fact_Live;
    public static String Fact_LiveStandalone;
    public static String Fact_NoLine_File;
    public static String Fact_NoLine_Outside;
    public static String Fact_NoLine_Project;
    public static String Fact_NoLine_Unknown;
    public static String Fact_Server;
    public static String Fact_Stale;
    public static String Fact_Unverified;
    public static String Group_Flat;
    public static String Group_Outside;
    public static String Group_Project;
    public static String Grouping_Label;
    public static String Grouping_Module;
    public static String Grouping_None;
    public static String Grouping_Rule;
    public static String Grouping_Severity;
    public static String Hint_ChangedLines;
    public static String Hint_Line_File;
    public static String Hint_Line_Outside;
    public static String Hint_Line_Project;
    public static String Hint_Line_Reported;
    public static String Hint_Line_Unknown;
    public static String Hint_Line_UnknownWas;
    public static String Hint_NotComparable;
    public static String Hint_NotFinished;
    public static String Hint_Origin_Check;
    public static String Hint_Origin_Live;
    public static String Hint_Origin_LiveStandalone;
    public static String Hint_Origin_Server;
    public static String Hint_Origin_Stale;
    public static String Hint_Origin_Unverified;
    public static String Kind_AccountingRegister;
    public static String Kind_AccumulationRegister;
    public static String Kind_Bot;
    public static String Kind_BusinessProcess;
    public static String Kind_CalculationRegister;
    public static String Kind_Catalog;
    public static String Kind_ChartOfAccounts;
    public static String Kind_ChartOfCalculationTypes;
    public static String Kind_ChartOfCharacteristicTypes;
    public static String Kind_CommonCommand;
    public static String Kind_CommonForm;
    public static String Kind_CommonModule;
    public static String Kind_Constant;
    public static String Kind_DataProcessor;
    public static String Kind_Document;
    public static String Kind_DocumentJournal;
    public static String Kind_Enum;
    public static String Kind_ExchangePlan;
    public static String Kind_ExternalDataProcessor;
    public static String Kind_ExternalDataSource;
    public static String Kind_ExternalReport;
    public static String Kind_FilterCriterion;
    public static String Kind_HttpService;
    public static String Kind_InformationRegister;
    public static String Kind_IntegrationService;
    public static String Kind_Report;
    public static String Kind_Sequence;
    public static String Kind_SettingsStorage;
    public static String Kind_Task;
    public static String Kind_WebService;
    public static String Kind_WebSocketClient;
    public static String Language;
    public static String Line_None;
    public static String Line_Number;
    public static String List_Earlier;
    public static String List_Later;
    public static String List_MoreHint;
    public static String List_Name;
    public static String Live_Failed_Crashed;
    public static String Live_Failed_EngineFile;
    public static String Live_Failed_Installation;
    public static String Live_Failed_Launch;
    public static String Live_Failed_Memory;
    public static String Live_Failed_Mirror;
    public static String Live_Failed_Protocol;
    public static String Live_Failed_RequestTimeout;
    public static String Live_Failed_Rules;
    public static String Live_Failed_StartTimeout;
    public static String Live_Installing;
    public static String Live_InstallingStart;
    public static String Live_LeftOut;
    public static String Live_LocalRules;
    public static String Live_OtherProject;
    public static String Live_Restarting;
    public static String Number_Separator;
    public static String Origin_Check;
    public static String Origin_Live;
    public static String Origin_Server;
    public static String Origin_Stale;
    public static String Origin_Unverified;
    public static String Page_Calculating;
    public static String Page_Calculating_Text;
    public static String Page_CheckClean;
    public static String Page_CheckNotListed;
    public static String Page_Checked;
    public static String Page_CheckedOf;
    public static String Page_Checking;
    public static String Page_CheckingProject;
    public static String Page_CheckingProject_Text;
    public static String Page_Checking_Text;
    public static String Page_Connect;
    public static String Page_Connect_Server;
    public static String Page_Connect_ServerNone;
    public static String Page_Connect_ServerProject;
    public static String Page_Connect_ServerProjectNone;
    public static String Page_Connect_Text;
    public static String Page_Denied;
    public static String Page_Denied_Text;
    public static String Page_EditedClean;
    public static String Page_Failed;
    public static String Page_FilterEmpty;
    public static String Page_FilterEmpty_Text;
    public static String Page_GoOn;
    public static String Page_IncompleteList;
    public static String Page_LiveFailed;
    public static String Page_LiveIdle;
    public static String Page_LiveOff;
    public static String Page_LiveOff_Module;
    public static String Page_LiveOff_Text;
    public static String Page_Loading;
    public static String Page_Loading_Of;
    public static String Page_Loading_Text;
    public static String Page_MineClean;
    public static String Page_MineClean_LiveOff;
    public static String Page_MineClean_NotLive;
    public static String Page_MineNone;
    public static String Page_MineNone_Text;
    public static String Page_MineServerClean;
    public static String Page_MineUnknown;
    public static String Page_MineUnknown_Failed;
    public static String Page_MineUnknown_Later;
    public static String Page_MineUnknown_NoBase;
    public static String Page_MineUnknown_NoCommits;
    public static String Page_MineUnknown_NoGit;
    public static String Page_MineUnknown_NoHistory;
    public static String Page_MineUnknown_Shallow;
    public static String Page_ModuleChecking;
    public static String Page_ModuleChecking_Text;
    public static String Page_ModuleClean;
    public static String Page_ModuleNotListed;
    public static String Page_ModuleServerClean;
    public static String Page_ModuleUnchecked;
    public static String Page_ModuleUnchecked_Limited;
    public static String Page_NeverLoaded;
    public static String Page_NeverLoaded_Text;
    public static String Page_NoModule;
    public static String Page_NoModule_Text;
    public static String Page_NoProject;
    public static String Page_NoProject_Text;
    public static String Page_Missing;
    public static String Page_Missing_Text;
    public static String Page_NotAnalysed;
    public static String Page_NotAnalysed_Text;
    public static String Page_NotBound;
    public static String Page_NotBound_Text;
    public static String Page_NotCompared;
    public static String Page_NotFinished;
    public static String Page_NotFinished_Text;
    public static String Page_Preparing;
    public static String Page_Preparing_Text;
    public static String Page_ProjectClean;
    public static String Page_ProjectPartlyChecked;
    public static String Page_ProjectServerClean;
    public static String Page_ProjectUnchecked;
    public static String Page_ProjectUnchecked_Text;
    public static String Page_Proposed;
    public static String Page_Proposed_Text;
    public static String Page_Searching;
    public static String Page_Searching_Text;
    public static String Page_Starting;
    public static String Page_StoppingCheck;
    public static String Page_StoppingCheck_Text;
    public static String Page_Unreachable;
    public static String Page_Unreachable_Text;
    public static String Page_WholeCount;
    public static String Part_Command;
    public static String Part_Cube;
    public static String Part_DimensionTable;
    public static String Part_Form;
    public static String Part_Function;
    public static String Part_ManagerModule;
    public static String Part_ObjectModule;
    public static String Part_Recalculation;
    public static String Part_RecordSetModule;
    public static String Part_Table;
    public static String Part_ValueManagerModule;
    public static String Plural_Issues;
    public static String Plural_MinutesOf;
    public static String Plural_ModulesOf;
    public static String Plural_New;
    public static String Root_ExternalConnection;
    public static String Root_ManagedApplication;
    public static String Root_OrdinaryApplication;
    public static String Root_Session;
    public static String Scope_Automatic;
    public static String Scope_Branch;
    public static String Scope_Choose;
    public static String Scope_Choose_Text;
    public static String Scope_MergeRequest;
    public static String Scope_MergeRequestShort;
    public static String Scope_Note_Dropped;
    public static String Scope_Note_NoBranch;
    public static String Scope_Note_NotAnalysed;
    public static String Scope_Unknown;
    public static String Search_Hint;
    public static String Search_Tooltip;
    public static String Severity_Blocking;
    public static String Severity_Critical;
    public static String Severity_Hide;
    public static String Severity_Major;
    public static String Severity_One_Blocker;
    public static String Severity_One_Critical;
    public static String Severity_One_Info;
    public static String Severity_One_Major;
    public static String Severity_One_Minor;
    public static String Severity_Other;
    public static String Severity_Partial;
    public static String Severity_Show;
    public static String State_CheckOutdated;
    public static String State_Checked;
    public static String State_CheckedLast;
    public static String State_CheckedLeft;
    public static String State_CheckedLong;
    public static String State_CheckedMinute;
    public static String State_CheckedOf;
    public static String State_Checking;
    public static String State_From;
    public static String State_HotspotsPartial;
    public static String State_HotspotsRefused;
    public static String State_Incomplete;
    public static String State_Listing;
    public static String State_ListingShort;
    public static String State_Live;
    public static String State_LiveDisabled;
    public static String State_LiveFailed;
    public static String State_Loading;
    public static String State_LoadingBranch;
    public static String State_LoadingBranchShort;
    public static String State_LoadingOf;
    public static String State_LoadingRequest;
    public static String State_LoadingScopeOf;
    public static String State_LoadingShort;
    public static String State_NotLoaded;
    public static String State_Outdated;
    public static String State_Preparing;
    public static String State_PreparingLong;
    public static String State_PreparingShort;
    public static String State_Searching;
    public static String State_Server;
    public static String State_Stopping;
    public static String State_WithoutServer;
    public static String Status_CheckLimited;
    public static String Status_CheckMostSevere;
    public static String Status_CheckUncovered;
    public static String Status_EditedOnly;
    public static String Status_Fixed;
    public static String Status_FixedShort;
    public static String Status_Mine;
    public static String Status_MineClean;
    public static String Status_MineNew;
    public static String Status_MineServerClean;
    public static String Status_NotCompared;
    public static String Status_NotComparedShort;
    public static String Status_NotFinished;
    public static String Status_Partial;
    public static String Status_ProjectUnchecked;
    public static String Status_Shown;
    public static String Status_Truncated;
    public static String Status_Whole;
    public static String Tab_Mine;
    public static String Tab_Mine_Short;
    public static String Tab_Module;
    public static String Tab_Module_Short;
    public static String Tab_Whole;
    public static String Tab_Whole_Short;
    public static String Time_DateFormat;
    public static String Time_From_Date;
    public static String Time_From_Today;
    public static String Time_In_Date;
    public static String Time_In_Today;

    static
    {
        NLS.initializeMessages(BUNDLE_NAME, IssuesMessages.class);
    }

    private IssuesMessages()
    {
    }

    /**
     * Fills a text. Numbers are written without separators.
     *
     * @param pattern the text with placeholders, not {@code null}
     * @param values the values, not {@code null}
     * @return the filled text, never {@code null}
     */
    public static String format(String pattern, Object... values)
    {
        Object[] texts = new Object[values.length];
        for (int i = 0; i < values.length; i++)
        {
            texts[i] = String.valueOf(values[i]);
        }
        return MessageFormat.format(pattern, texts);
    }

    /**
     * Writes a big number in groups of three digits.
     *
     * @param number the number, not negative
     * @return the number, never {@code null}
     */
    static String grouped(int number)
    {
        return String.valueOf(number).replaceAll("(?<=\\d)(?=(\\d{3})+$)", Number_Separator); //$NON-NLS-1$
    }

    /**
     * Writes a number with a word in the right form.
     *
     * @param number the number, not negative
     * @param forms two or three forms of the word separated by a vertical bar: for one and for many, or for one,
     *     for two and for five, not {@code null}
     * @return the number and the word, never {@code null}
     */
    static String count(int number, String forms)
    {
        String[] words = forms.split("\\|"); //$NON-NLS-1$
        return number + " " + words[words.length == 2 ? (number == 1 ? 0 : 1) : slavicForm(number)]; //$NON-NLS-1$
    }

    private static int slavicForm(int number)
    {
        int tens = number % 100;
        int ones = number % 10;
        if (tens >= 11 && tens <= 14 || ones == 0 || ones >= 5)
        {
            return 2;
        }
        return ones == 1 ? 0 : 1;
    }
}
