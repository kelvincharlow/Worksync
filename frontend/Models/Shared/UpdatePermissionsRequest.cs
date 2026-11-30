namespace Worksync.Frontend.Models.Shared;

public class UpdatePermissionsRequest
{
    public List<string> Permissions { get; set; } = new();
}