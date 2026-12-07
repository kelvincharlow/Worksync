using System.Globalization;
using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Services.Projects;

/// <summary>Allowlisted, same-project navigation hints. Destination pages reauthorize every load.</summary>
public static class ProjectWorkNavigation
{
    private static readonly HashSet<string> Screens = new(StringComparer.Ordinal)
    { "testing", "bugs", "planning", "views", "list", "board", "my-work", "technical-overview", "development-overview", "testing-overview", "team-workload" };

    public static string? Normalize(string projectId, string? candidate)
    {
        if (!Guid.TryParseExact(projectId, "D", out var project) || string.IsNullOrWhiteSpace(candidate)
            || candidate.Length > 600 || !candidate.StartsWith("/projects/", StringComparison.Ordinal)
            || candidate.Any(c => char.IsControl(c) || c is '\\' or '#')) return null;
        var parts = candidate.Split('?', 2);
        var path = parts[0].Split('/');
        if (path.Length != 4 || path[1] != "projects" || !Guid.TryParseExact(path[2], "D", out var target)
            || target != project || !Screens.Contains(path[3])) return null;
        var screen = path[3];
        var values = new Dictionary<string, string?>();
        foreach (var pair in (parts.Length == 2 ? parts[1] : "").Split('&', StringSplitOptions.RemoveEmptyEntries))
        {
            var fields = pair.Split('=', 2);
            if (fields.Length != 2) return null;
            var key = Uri.UnescapeDataString(fields[0].Replace('+', ' '));
            var text = Uri.UnescapeDataString(fields[1].Replace('+', ' '));
            if (values.ContainsKey(key)) return null;
            var valid = key switch
            {
                "view" => screen == "bugs" && text is "list" or "board",
                "queue" => screen is "bugs" or "views" or "list" or "board" && text is "all" or "assigned" or "reported" or "verification",
                "kind" => screen is "views" or "list" or "board" && text is "tasks" or "bugs",
                "scope" => screen is "planning" or "views" or "list" or "board" && text is "mine" or "all",
                "type" => screen is "planning" or "views" or "list" or "board" && (text == "ALL" || Enum.GetNames<WorkItemType>().Contains(text)),
                "status" => screen == "my-work" ? text == "ALL" || WorkItemStatusGroups.OrdinaryStatuses.Any(status => status.ToString() == text)
                    : screen is "bugs" or "planning" or "views" or "list" or "board" && (text == "ALL" || Enum.GetNames<WorkItemStatus>().Contains(text)),
                "page" => int.TryParse(text, NumberStyles.None, CultureInfo.InvariantCulture, out var page) && (long)page * 20 <= int.MaxValue,
                "unassigned" => screen == "team-workload" && text is "true" or "false",
                _ => false
            };
            if (!valid) return null;
            values[key] = text;
        }
        return AddQuery($"/projects/{project:D}/{screen}", values);
    }

    private static string AddQuery(string path, Dictionary<string,string?> values) => values.Count == 0 ? path
        : path + "?" + string.Join("&", values.Select(p => Uri.EscapeDataString(p.Key) + "=" + Uri.EscapeDataString(p.Value ?? "")));

    public static string ReturnPath(string projectId, string? candidate) => Normalize(projectId, candidate)
        ?? (Guid.TryParseExact(projectId, "D", out var id) ? $"/projects/{id:D}/planning" : "/projects");

    public static string DetailLink(string projectId, Guid itemId, string? origin)
    {
        if (!Guid.TryParseExact(projectId, "D", out var project)) return "/projects";
        var path = $"/projects/{project:D}/work-items/{itemId:D}";
        var normalized = Normalize(projectId, origin);
        return normalized is null ? path : path + "?returnTo=" + Uri.EscapeDataString(normalized);
    }

    public static string ReturnLabel(string projectId, string? candidate)
    {
        var path = ReturnPath(projectId, candidate).Split('?')[0];
        return path.Split('/').Last() switch
        {
            "testing" => "Back to Testing", "bugs" => "Back to Bugs Queue", "my-work" => "Back to My Assigned Tasks", "list" => "Back to List", "board" => "Back to Board",
            "views" => "Back to Views", "technical-overview" => "Back to Technical Overview",
            "development-overview" => "Back to Development Overview", "testing-overview" => "Back to Testing Overview",
            "team-workload" => "Back to Team Workload", "projects" => "Back to My Projects", _ => "Back to Planning"
        };
    }
}
