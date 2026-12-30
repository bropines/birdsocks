package main

import (
	"context"
	"strings"

	"github.com/netbirdio/netbird/client/iface/netstack"
	"google.golang.org/grpc"
	"google.golang.org/protobuf/types/known/wrapperspb"
)

// Keep BirdSocks-specific diagnostics separate from the upstream daemon
// protocol. The same interceptor enforces privileged local access.
func registerInspector(s *grpc.Server) {
	s.RegisterService(&grpc.ServiceDesc{
		ServiceName: "birdsocks.Inspector", HandlerType: (*interface{})(nil),
		Methods: []grpc.MethodDesc{{MethodName: "Inspect", Handler: func(srv any, ctx context.Context, decode func(any) error, interceptor grpc.UnaryServerInterceptor) (any, error) {
			req := new(wrapperspb.StringValue)
			if err := decode(req); err != nil {
				return nil, err
			}
			handler := func(ctx context.Context, request any) (any, error) {
				action, name, _ := strings.Cut(request.(*wrapperspb.StringValue).Value, "\n")
				var result string
				var err error
				if action == "exit_route" || action == "exit_probe" {
					result, err = netstack.InspectExit(ctx, action == "exit_probe")
				} else {
					result, err = netstack.Inspect(ctx, action, name)
				}
				if err != nil {
					return nil, err
				}
				return wrapperspb.String(result), nil
			}
			if interceptor == nil {
				return handler(ctx, req)
			}
			return interceptor(ctx, req, &grpc.UnaryServerInfo{Server: srv, FullMethod: "/birdsocks.Inspector/Inspect"}, handler)
		}}},
	}, struct{}{})
}
