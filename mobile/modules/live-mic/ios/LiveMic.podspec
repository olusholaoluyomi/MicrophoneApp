Pod::Spec.new do |s|
  s.name           = 'LiveMic'
  s.version        = '1.0.0'
  s.summary        = 'Sends the phone microphone to a Bluetooth speaker'
  s.description    = 'Live microphone engine for Phone Mic PA'
  s.author         = 'Phone Mic PA'
  s.homepage       = 'https://github.com/olusholaoluyomi/MicrophoneApp'
  s.license        = { :type => 'Proprietary', :text => 'All rights reserved' }
  s.platforms      = { :ios => '16.4' }
  s.swift_version  = '5.9'
  s.source         = { git: '' }
  s.static_framework = true

  s.dependency 'ExpoModulesCore'
  s.frameworks = 'AVFoundation'

  s.pod_target_xcconfig = { 'DEFINES_MODULE' => 'YES' }
  s.source_files = '**/*.{h,c,swift}'
  s.public_header_files = 'MicCore.h'
end
