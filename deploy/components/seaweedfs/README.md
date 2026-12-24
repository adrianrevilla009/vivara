# seaweedfs

An object store that speaks S3, in one process. Today it holds the backups (bucket `backups`), written by the component
[`backup`](../backup/README.md).

It runs in the same cluster as what it protects, because everything here runs on one computer. A copy that survives the loss of the
cluster needs a store somewhere else: on Azure that is Blob Storage.

Only the S3 port can be reached, and only from the namespaces that make backups. The ports for administration have no password, so
they stay inside the pod: `kubectl --context k3d-vivara -n vivara-seaweedfs exec -it seaweedfs-0 -- weed shell`.
