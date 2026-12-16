using System.ComponentModel.DataAnnotations;
using System.Text.Json.Serialization;

namespace Worksync.Frontend.Models.Users;

public class ReasonRequest
{
    [Required]
    [MinLength(20, ErrorMessage = "Reason must contain at least 20 characters.")]
    [StringLength(1000, ErrorMessage = "Reason must not exceed 1000 characters.")]
    public string Reason { get; set; } = string.Empty;
}