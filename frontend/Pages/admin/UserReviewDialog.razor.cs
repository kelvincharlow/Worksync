
using Microsoft.AspNetCore.Components;
using MudBlazor;
using Worksync.Frontend.Models.Shared;
using Worksync.Frontend.Services;

namespace Worksync.Frontend.Components.Admin;

public partial class UserReviewDialog
{
    [CascadingParameter]
    private IMudDialogInstance MudDialog { get; set; } = default!;

    [Parameter]
    public string UserId { get; set; } = string.Empty;

    private UserRecord? _user;
    private bool _isLoading = true;
    private bool _isSubmitting;
    private string? _loadError;
    private string? _actionError;
    private string? _pendingAction;
    private string _reason = string.Empty;

    private bool IsDestructiveAction =>
        _pendingAction is "reject" or "block";
    private bool HasProjectCreatePermission =>
    _user?.Permissions?.Contains(
        "PROJECT_CREATE",
        StringComparer.OrdinalIgnoreCase) == true;

    private string ActionHeading => _pendingAction switch
    {
        "approve" => "Approve registration",
        "grant-project-create" => "Grant Project Creation Access",
        "revoke-project-create" => "Revoke Project Creation Access",
        "reject" => "Reject registration",
        "block" => "Block account",
        "unblock" => "Unblock account",
        _ => "Confirm action"
    };

    private string ActionExplanation => _pendingAction switch
    {
        "approve" => "The user will become ACTIVE and gain access according to their role.",
        "grant-project-create" => "This will allow the user to create new projects in WorkSync. Their existing permissions will be preserved.",
        "revoke-project-create" => "Remove only PROJECT_CREATE; preserve all other organization permissions and existing project memberships.",
        "reject" => "The registration will become REJECTED. Rejected accounts cannot sign in.",
        "block" => "The account will become BLOCKED and immediately lose access to protected endpoints.",
        "unblock" => "The blocked account will return to ACTIVE status.",
        _ => string.Empty
    };

    protected override async Task OnInitializedAsync()
    {
        await LoadUserAsync();
    }

    private async Task LoadUserAsync()
    {
        _isLoading = true;
        _loadError = null;

        try
        {
            var result = await UserApi.GetAdminUserByIdAsync(UserId);

            if (result.IsSuccess && result.Data is not null)
            {
                _user = result.Data;
            }
            else
            {
                _loadError = result.StatusCode switch
                {
                    403 => "You do not have administrator permission to view this account.",
                    404 => "This user account was not found.",
                    _ => result.ErrorMessage ?? "Could not load user details."
                };
            }
        }
        finally
        {
            _isLoading = false;
        }
    }

    private void StartAction(string action)
    {
        _actionError = null;
        _reason = string.Empty;
        _pendingAction = action;
    }

    
private void BackToDetails()
{
    if (_isSubmitting) return;

    _actionError = null;

    // If the admin chooses "Not now" after approval,
    // close the dialog and refresh the user list.
    if (_pendingAction == "grant-project-create")
    {
        MudDialog.Close(DialogResult.Ok(_user));
        return;
    }

    // For other actions, return to the user details.
    _pendingAction = null;
}


    
private void Close()
{
    if (_isSubmitting) return;

    if (_pendingAction == "grant-project-create" && _user is not null)
    {
        MudDialog.Close(DialogResult.Ok(_user));
        return;
    }

    MudDialog.Cancel();
}


    
private async Task ApplyActionAsync()
{
    if (_isSubmitting || _user is null || _pendingAction is null)
        return;

    if (_reason.Trim().Length > 500)
    {
        _actionError = "Reason must not exceed 500 characters.";
        return;
    }

    _isSubmitting = true;
    _actionError = null;

    try
    {
        if (_pendingAction is "grant-project-create" or "revoke-project-create")
        {
            var current = await UserApi.GetAdminUserByIdAsync(_user.Id);
            if (!current.IsSuccess || current.Data is null)
            {
                _actionError = current.ErrorMessage ?? "Unable to refresh account permissions.";
                return;
            }
            _user = current.Data;
        }
        var result = _pendingAction switch
        {
            "approve" => await UserApi.ApproveUserAsync(_user.Id),

            "reject" => await UserApi.RejectUserAsync(_user.Id, _reason),

            "block" => await UserApi.ChangeUserStatusAsync(
                _user.Id, "BLOCKED", _reason),

            "unblock" => await UserApi.ChangeUserStatusAsync(
                _user.Id, "ACTIVE", _reason),

            "grant-project-create" => await UserApi.UpdateUserPermissionsAsync(
                _user.Id,
                _user.Permissions
                    .Append("PROJECT_CREATE")
                    .Distinct(StringComparer.OrdinalIgnoreCase)
                    .ToList()),

            "revoke-project-create" => await UserApi.UpdateUserPermissionsAsync(
                _user.Id, _user.Permissions.Where(p => !string.Equals(p, "PROJECT_CREATE", StringComparison.OrdinalIgnoreCase)).ToList()),

            _ => ApiResult<UserRecord>.Fail("Unsupported action.")
        };

        if (result.IsSuccess && result.Data is not null)
        {
            _user = result.Data;

            if (_pendingAction == "approve"
                && _user.Status == "ACTIVE"
                && !HasProjectCreatePermission)
            {
                _pendingAction = "grant-project-create";
                _reason = string.Empty;
                return;
            }

            if (_pendingAction == "grant-project-create")
            {
                Snackbar.Add(
                    "Project Creation Access has been granted.",
                    Severity.Success);
            }
            else
            {
                Snackbar.Add(
                    $"{_user.FirstName} {_user.LastName}: status updated to {FormatStatus(_user.Status)}.",
                    Severity.Success);
            }

            MudDialog.Close(DialogResult.Ok(_user));
            return;
        }

        _actionError = result.StatusCode switch
        {
            400 => result.ErrorMessage ?? "The request contains invalid information.",
            403 => result.ErrorMessage ??
                   "Forbidden: ACTIVE ADMIN access is required for this operation.",
            404 => result.ErrorMessage ?? "User account not found.",
            409 => result.ErrorMessage ??
                   "This operation is not permitted because of the user's current status.",
            _ => result.ErrorMessage ?? "Could not complete the requested action."
        };
    }
    finally
    {
        _isSubmitting = false;
    }
}

    private static string GetInitials(UserRecord user)
    {
        var f = user.FirstName?.Trim();
        var l = user.LastName?.Trim();

        if (!string.IsNullOrEmpty(f) && !string.IsNullOrEmpty(l))
            return $"{char.ToUpperInvariant(f[0])}{char.ToUpperInvariant(l[0])}";

        return !string.IsNullOrEmpty(user.Email)
            ? char.ToUpperInvariant(user.Email[0]).ToString()
            : "U";
    }

    private static string FormatStatus(string status) => status switch
    {
        "PENDING_APPROVAL" => "Pending",
        "ACTIVE" => "Active",
        "REJECTED" => "Rejected",
        "BLOCKED" => "Blocked",
        _ => status
    };

    private static string FormatDate(DateTimeOffset? date) =>
        date?.ToLocalTime().ToString("d MMM yyyy") ?? "—";
}
