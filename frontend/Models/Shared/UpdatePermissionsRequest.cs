namespace Worksync.Frontend.Models.Shared;

public class UpdatePermissionsRequest
{
    public List<string> Permissions { get; set; } = new();
    public string Reason { get; set; } = string.Empty;
}