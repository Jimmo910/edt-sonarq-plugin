/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui;

import org.eclipse.osgi.util.NLS;

/** Localized UI messages. */
public final class Messages extends NLS
{
    private static final String BUNDLE_NAME = "ru.jimmo.edt.sonarq.ui.messages"; //$NON-NLS-1$

    public static String AnalysisJob_Name;
    public static String Analysis_AlreadyRunning;
    public static String Analysis_BranchChanged;
    public static String Analysis_Cancelled;
    public static String Analysis_CheckingTarget;
    public static String Analysis_CiBranchUnknown;
    public static String Analysis_CiFailed;
    public static String Analysis_CiTriggered;
    public static String Analysis_Confirm_BranchBody;
    public static String Analysis_Confirm_BranchTitle;
    public static String Analysis_Confirm_MainBody;
    public static String Analysis_Confirm_MainTitle;
    public static String Analysis_Confirm_MainUnknownBody;
    public static String Analysis_Confirm_OnlyBody;
    public static String Analysis_Confirm_OnlyTitle;
    public static String Analysis_Confirm_OnlyUnknownBody;
    public static String Analysis_Done;
    public static String Analysis_ExtraArgsTarget;
    public static String Analysis_NoBslOnServer;
    public static String Analysis_Refused_EditionUnknown;
    public static String Analysis_Refused_MainBranchUnknown;
    public static String Analysis_Refused_RequestFailed;
    public static String Analysis_ScannerFailed;
    public static String Analysis_ScannerNotFound;
    public static String Analysis_ScannerRunning;
    public static String Analysis_ServerProcessing;
    public static String Analysis_ServerTimeout;
    public static String Analysis_WaitCancelled;
    public static String AnchorMemoryJob_Name;
    public static String AutoSyncJob_Name;
    public static String BslChecksPage_ApplyProfile;
    public static String BslChecksPage_Column_Key;
    public static String BslChecksPage_Column_Name;
    public static String BslChecksPage_Counter;
    public static String BslChecksPage_Description;
    public static String BslChecksPage_DescriptionTitle;
    public static String BslChecksPage_Description_Empty;
    public static String BslChecksPage_DisableAll;
    public static String BslChecksPage_DocsLink;
    public static String BslChecksPage_Empty;
    public static String BslChecksPage_EnableAll;
    public static String BslChecksPage_EvidenceTooltip;
    public static String BslChecksPage_FetchCatalog;
    public static String BslChecksPage_FetchFailed;
    public static String BslChecksPage_FetchJob_Name;
    public static String BslChecksPage_FetchWarning;
    public static String BslChecksPage_Filter_Hint;
    public static String BslChecksPage_GroupByLabel;
    public static String BslChecksPage_GroupBy_None;
    public static String BslChecksPage_GroupBy_Tag;
    public static String BslChecksPage_GroupBy_Type;
    public static String BslChecksPage_GroupCounter;
    public static String BslChecksPage_NoTags;
    public static String BslChecksPage_ProfileHint;
    public static String BslChecksPage_RowTooltip_Tags;
    public static String BslChecksPage_RowTooltip_Type;
    public static String BslChecksPage_RuleDocsLink;
    public static String BslInstaller_Downloading;
    public static String BslInstaller_Unpacking;
    public static String IssuesView_BranchMissing;
    public static String IssuesView_Column_Location;
    public static String IssuesView_Column_Message;
    public static String IssuesView_Column_Rule;
    public static String IssuesView_Column_Severity;
    public static String IssuesView_Error_DetailsLink;
    public static String IssuesView_Error_DetailsTitle;
    public static String IssuesView_FileMissing_Tooltip;
    public static String IssuesView_FileUnavailable;
    public static String IssuesView_FilterText_Hint;
    public static String IssuesView_GroupByFile;
    public static String IssuesView_GroupByRule;
    public static String IssuesView_GroupBySeverity;
    public static String IssuesView_ProjectMenu;
    public static String IssuesView_RefreshAction;
    public static String IssuesView_RunAnalysisAction;
    public static String IssuesView_SendBranchToAnalysis;
    public static String IssuesView_SeverityMenu;
    public static String IssuesView_Status_AuthError;
    public static String IssuesView_Status_Cancelled;
    public static String IssuesView_Status_Error;
    public static String IssuesView_Status_Loaded;
    public static String IssuesView_Status_LoadedNoBranch;
    public static String IssuesView_Status_NotConfigured;
    public static String IssuesView_Status_Outdated;
    public static String IssuesView_Status_Running;
    public static String IssuesView_Status_Truncated;
    public static String IssuesView_Status_TruncatedLocal;
    public static String IssuesView_Status_UnexpectedError;
    public static String IssuesView_Status_UnmappedCount;
    public static String IssuesView_SuppressAction;
    public static String IssuesView_TypeMenu;
    public static String IssuesView_UnmappedGroup;
    public static String LocalAnalysis_ExitCode;
    public static String LocalAnalysis_FullLog;
    public static String LocalAnalysis_OutOfMemory;
    public static String LocalProgress_Analyzing;
    public static String LocalProgress_PrepareEngine;
    public static String LocalProgress_Task;
    public static String MarkerSyncJob_Name;
    public static String PreferencePage_AutoSync;
    public static String PreferencePage_AutoSyncMinutes;
    public static String PreferencePage_Browse;
    public static String PreferencePage_BslFilter_All;
    public static String PreferencePage_BslFilter_Executables;
    public static String PreferencePage_BslLsMaxHeap;
    public static String PreferencePage_BslLsMaxHeapHint;
    public static String PreferencePage_BslLsPath;
    public static String PreferencePage_BslPathRequired;
    public static String PreferencePage_BslSource;
    public static String PreferencePage_BslSource_Download;
    public static String PreferencePage_BslSource_Local;
    public static String PreferencePage_BslVerify;
    public static String PreferencePage_BslVerifyFail;
    public static String PreferencePage_BslVerifyOk;
    public static String PreferencePage_CiSecret;
    public static String PreferencePage_CiUrl;
    public static String PreferencePage_DeleteEngine;
    public static String PreferencePage_DeleteEngineConfirm;
    public static String PreferencePage_DeleteEngineTitle;
    public static String PreferencePage_Description;
    public static String PreferencePage_EngineNotInstalled;
    public static String PreferencePage_ExtraArgs;
    public static String PreferencePage_LaunchGroup;
    public static String PreferencePage_LaunchMode;
    public static String PreferencePage_LocalGroup;
    public static String PreferencePage_MarkersGroup;
    public static String PreferencePage_Mode;
    public static String PreferencePage_Mode_CiTrigger;
    public static String PreferencePage_Mode_Local;
    public static String PreferencePage_Mode_LocalAuto;
    public static String PreferencePage_Mode_LocalPath;
    public static String PreferencePage_Mode_Server;
    public static String PreferencePage_ScannerPath;
    public static String PreferencePage_ServerUrl;
    public static String PreferencePage_ShowMarkers;
    public static String PreferencePage_ShowMarkersHint;
    public static String PreferencePage_TestConnection;
    public static String PreferencePage_TestFailure;
    public static String PreferencePage_TestSuccess;
    public static String PreferencePage_TimeoutSeconds;
    public static String PreferencePage_Token;
    public static String PropertyPage_BaseBranch;
    public static String PropertyPage_BaseBranchHint;
    public static String PropertyPage_Branch;
    public static String PropertyPage_BranchHint;
    public static String PropertyPage_FindKey;
    public static String PropertyPage_FindKeyNoMatch;
    public static String PropertyPage_PathPrefix;
    public static String PropertyPage_PathPrefix_Hint;
    public static String PropertyPage_ProjectKey;
    public static String PropertyPage_ProjectKey_Hint;
    public static String PropertyPage_RefreshSubsystems;
    public static String PropertyPage_ScopeGroup;
    public static String PropertyPage_Subsystems;
    public static String PropertyPage_SubsystemsHint;
    public static String RefreshJob_LocalName;
    public static String RefreshJob_Name;
    public static String RulePanel_Loading;
    public static String SonarPrefs_BslEngine_InstalledVersion;
    public static String SonarPrefs_BslLsUpdateChannel_Fixed;
    public static String SonarPrefs_BslLsUpdateChannel_Label;
    public static String SonarPrefs_BslLsUpdateChannel_Prerelease;
    public static String SonarPrefs_BslLsUpdateChannel_Stable;
    public static String StoredSecrets_Button;
    public static String StoredSecrets_ButtonHint;
    public static String StoredSecrets_ConfirmBody;
    public static String StoredSecrets_ConfirmTitle;
    public static String StoredSecrets_Description;
    public static String StoredSecrets_Empty;
    public static String StoredSecrets_InUse;
    public static String StoredSecrets_Kind_CiSecret;
    public static String StoredSecrets_Kind_Token;
    public static String StoredSecrets_Remove;
    public static String StoredSecrets_RemoveFailed;
    public static String StoredSecrets_Title;
    public static String StoredSecrets_UnknownUrl;
    public static String Suppress_Refused_Ambiguous;
    public static String Suppress_Refused_AlreadySuppressed;
    public static String Suppress_Refused_FileChanged;
    public static String Suppress_Refused_NoAnchor;
    public static String Suppress_Refused_Title;
    public static String Suppress_Refused_Unavailable;
    public static String Suppress_Refused_Uncertain;
    public static String Suppress_Refused_UnsavedChanges;
    public static String Suppress_ResolutionLabel;
    public static String Suppress_Stale_Message;
    public static String Suppress_Stale_Title;

    static
    {
        NLS.initializeMessages(BUNDLE_NAME, Messages.class);
    }

    private Messages()
    {
    }
}
