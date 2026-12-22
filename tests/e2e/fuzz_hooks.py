"""Schemathesis hooks for fuzz.sh."""

import schemathesis


@schemathesis.hook
def filter_headers(context, headers):
    """Leaves out header names with an underscore.

    Envoy refuses them before it looks at the route, in plain text that no policy
    can change. The refusal stays: `x_user` could pass for `x-user` behind it.
    """
    return not any("_" in name for name in headers or {})
