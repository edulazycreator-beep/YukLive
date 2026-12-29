module ophonelive/server

go 1.26.0

require (
	github.com/coder/websocket v1.8.17
	golang.org/x/crypto v0.62.0
)

require (
	golang.org/x/net v0.65.0 // indirect
	golang.org/x/text v0.45.0 // indirect
)

replace golang.org/x/crypto => github.com/golang/crypto v0.62.0

replace golang.org/x/net => github.com/golang/net v0.65.0

replace golang.org/x/text => github.com/golang/text v0.45.0

replace golang.org/x/sys => github.com/golang/sys v0.51.0

replace golang.org/x/term => github.com/golang/term v0.49.0

replace golang.org/x/tools => github.com/golang/tools v0.54.0

replace golang.org/x/mod => github.com/golang/mod v0.44.0

replace golang.org/x/sync => github.com/golang/sync v0.25.0
