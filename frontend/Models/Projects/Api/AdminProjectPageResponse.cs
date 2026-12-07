namespace Worksync.Frontend.Models.Projects.Api;
public sealed class AdminProjectPageResponse
{
    public List<AdminProjectResponse> Content { get; set; } = [];
    public int Page { get; set; }
    public int Size { get; set; }
    public long TotalElements { get; set; }
}
public sealed class AdminProjectResponse
{
    public string Id { get; set; } = "";
    public string Name { get; set; } = "";
    public string Status { get; set; } = "";
    public string OwnerDisplayName { get; set; } = "";
    public DateTimeOffset CreatedAt { get; set; }
    public long MembershipCount { get; set; }
}
