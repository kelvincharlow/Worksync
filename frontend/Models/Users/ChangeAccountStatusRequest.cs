using System.ComponentModel.DataAnnotations;
using System.Text.Json.Serialization;

namespace Worksync.Frontend.Models.Users;

public class ChangeAccountStatusRequest
{
    [Required(ErrorMessage = "Target status is required.")]
    [RegularExpression(@"^(ACTIVE|BLOCKED)$", ErrorMessage = "Status must be ACTIVE or BLOCKED.")]
    public string Status { get; set; } = string.Empty;

    [MinLength(20, ErrorMessage = "Reason must contain at least 20 characters.")]
    [StringLength(1000, ErrorMessage = "Reason must not exceed 1000 characters.")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Reason { get; set; }
}