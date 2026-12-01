using System.Text.Json.Serialization;

namespace Worksync.Frontend.Models.Projects.Api;

public class AddProjectMemberApiRequest
{
    public string UserId { get; set; } = string.Empty;

    public string Role { get; set; } = string.Empty;

    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Responsibility { get; set; }
}